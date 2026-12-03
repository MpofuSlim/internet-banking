package zw.co.innbucks.online.banking.service.impl;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.dhatim.fastexcel.Workbook;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.dto.IndividualOnboardingDto;
import zw.co.innbucks.online.banking.domain.dto.bulk.BulkAccountDto;
import zw.co.innbucks.online.banking.domain.dto.bulk.BulkCorporateOnboardingPayload;
import zw.co.innbucks.online.banking.domain.dto.bulk.BulkCorporateRowDto;
import zw.co.innbucks.online.banking.domain.dto.bulk.BulkIndividualOnboardingPayload;
import zw.co.innbucks.online.banking.domain.dto.bulk.BulkIndividualRowDto;
import zw.co.innbucks.online.banking.domain.dto.bulk.BulkOnboardingReportDto;
import zw.co.innbucks.online.banking.domain.dto.bulk.BulkRowReportDto;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.BulkOnboardingType;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.dto.AccountInquiryResponseDto;
import zw.co.innbucks.online.banking.repository.ClientAccountRepository;
import zw.co.innbucks.online.banking.repository.ParticipantRepository;
import zw.co.innbucks.online.banking.service.BackOfficeChangeRequestService;
import zw.co.innbucks.online.banking.service.BulkOnboardingService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.service.impl.bulk.BulkFileReader;
import zw.co.innbucks.online.banking.service.impl.bulk.BulkFileReader.Column;
import zw.co.innbucks.online.banking.service.impl.handler.PendingUsernameGuard;
import zw.co.innbucks.online.banking.util.ResponseCodes;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Bulk onboarding of individuals and corporates. See {@link BulkOnboardingService}.
 *
 * <p>Every rule a row is held to is the rule single onboarding already applies — the same DTO
 * constraints, the same "username taken" and "already pending" checks, the same unique corporate name,
 * the same bank look-up before an account is linked. A file only adds what a file needs: no duplicate
 * username, company or account within it, and at least one account on every row.
 *
 * <p>Nothing here writes. The rows a checker approves are the rows this check produced, with each
 * account as the BANK described it, so the request shows the checker every holder's name.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BulkOnboardingServiceImpl implements BulkOnboardingService {

	static final int MAX_ACCOUNTS_PER_ROW  = 5;
	/** Every account is a bank look-up on check AND again on submit; this bounds the work and the exposure. */
	static final int MAX_ACCOUNTS_PER_FILE = 300;

	/** Words a company's name carries or drops at the bank that do not tell two companies apart. */
	private static final Set<String> COMPANY_NOISE = Set.of("PVT", "PRIVATE", "LTD", "LIMITED", "THE", "CO",
			"COMPANY", "INC", "PLC", "TA", "T");

	private static final Pattern ACCOUNT_NUMBER = Pattern.compile("^[A-Za-z0-9-]{4,34}$");
	private static final Pattern SEPARATORS     = Pattern.compile("[;,\\s]+");

	static final List<Column> INDIVIDUAL_COLUMNS = List.of(
			new Column("firstName", "First name", true, Set.of("name", "firstnames")),
			new Column("lastName", "Surname", true, Set.of("lastname", "last name")),
			new Column("email", "Email", true, Set.of("emailaddress")),
			new Column("msisdn", "Mobile", true, Set.of("mobilenumber", "phone", "phonenumber", "cellphone")),
			new Column("username", "Username", true, Set.of("user", "login")),
			new Column("transactionConfirmation", "Transaction confirmation", false,
					Set.of("confirmation", "transactionconfirmationenabled", "confirmationcode")),
			new Column("accountNumbers", "Account numbers", true, Set.of("accountnumber", "accounts", "account")));

	static final List<Column> CORPORATE_COLUMNS = List.of(
			new Column("name", "Company name", true, Set.of("name", "corporatename", "corporate", "company")),
			new Column("email", "Email", true, Set.of("emailaddress")),
			new Column("authType", "Sign-off type", true, Set.of("authtype", "authorisationtype", "authorizationtype")),
			new Column("accountNumbers", "Account numbers", true, Set.of("accountnumber", "accounts", "account")));

	private final BulkFileReader                 reader;
	private final Validator                      validator;
	private final UserService                    userService;
	private final PendingUsernameGuard           pendingGuard;
	private final ParticipantRepository          participantRepository;
	private final ClientAccountRepository        clientAccountRepository;
	private final TransactionService             transactionService;
	private final BackOfficeChangeRequestService changeRequestService;
	private final AuditEventPublisher            auditEventPublisher;

	// ------------------------------------------------------------------ template

	@Override
	@SneakyThrows
	public byte[] template(BulkOnboardingType type, String format) {

		var columns = columns(type);
		if ("csv".equalsIgnoreCase(format)) {
			// The byte-order mark tells Excel the file is UTF-8, so names with accents open correctly.
			var header = columns.stream().map(Column::header).collect(Collectors.joining(","));
			return ("﻿" + header + "\r\n").getBytes(StandardCharsets.UTF_8);
		}
		var out = new ByteArrayOutputStream();
		var workbook = new Workbook(out, "InnBucks admin portal", "1.0");
		var sheet = workbook.newWorksheet(type == BulkOnboardingType.INDIVIDUALS ? "Individuals" : "Corporates");
		for (int c = 0; c < columns.size(); c++) {
			sheet.value(0, c, columns.get(c).header());
			sheet.style(0, c).bold().set();
			sheet.width(c, 24);
		}
		// Text, not number: an account or mobile number typed into a number cell loses its leading zeros.
		sheet.range(1, 0, BulkFileReader.MAX_ROWS, columns.size() - 1).style().format("@").set();
		var notes = workbook.newWorksheet("How to fill it");
		var lines = instructions(type);
		for (int r = 0; r < lines.size(); r++) {
			notes.value(r, 0, lines.get(r));
		}
		notes.width(0, 120);
		workbook.finish();
		return out.toByteArray();
	}

	private static List<String> instructions(BulkOnboardingType type) {

		var lines = new ArrayList<String>();
		lines.add("One row per client, on the first sheet, under the header row. Keep the header as it is.");
		lines.add(String.format("At most %d rows per file. Blank rows are skipped.", BulkFileReader.MAX_ROWS));
		if (type == BulkOnboardingType.INDIVIDUALS) {
			lines.add("First name, Surname, Email: required.");
			lines.add("Mobile: required, 9 to 15 digits, for example 263771234567.");
			lines.add("Username: required, 5 to 25 letters, digits, '.' or '_', starting and ending with a letter or digit.");
			lines.add("Transaction confirmation: yes or no. Blank means yes (a code confirms each payment).");
		} else {
			lines.add("Company name: required, unique. Email: required.");
			lines.add("Sign-off type: SIMPLE, BASIC, EXTENDED or TIERED. TIERED needs approval tiers set afterwards.");
			lines.add("Users are added on the company's Users screen once it is onboarded.");
		}
		lines.add(String.format("Account numbers: at least one, up to %d, separated by ';'. The first is the "
				+ "default account. Each is looked up at the bank, and the request shows the holder's name.",
				MAX_ACCOUNTS_PER_ROW));
		lines.add("Nothing is created until the whole file passes the check, and a second officer approves it.");
		return lines;
	}

	// ------------------------------------------------------------------ check and submit

	@Override
	public BulkOnboardingReportDto check(BulkOnboardingType type, MultipartFile file) {

		var report = prepare(type, file).report();
		// A check reads holder names and mobile numbers of up to MAX_ACCOUNTS_PER_FILE accounts at once,
		// so it leaves a record of who did it and how much, even though it changes nothing.
		var details = new LinkedHashMap<String, Object>();
		details.put("operation", type.operation().name());
		details.put("fileName", report.getFileName());
		details.put("rows", report.getRowCount());
		details.put("accountsLookedUp", report.getRows() == null ? 0
				: report.getRows().stream().mapToInt(row -> row.getAccounts() == null ? 0 : row.getAccounts().size()).sum());
		details.put("rowsToFix", countBad(report));
		auditEventPublisher.publishSuccess(AuditAction.BULK_ONBOARDING_FILE_CHECKED, "BulkOnboardingFile", null, details);
		return report;
	}

	@Override
	@SneakyThrows
	public BulkOnboardingReportDto submit(BulkOnboardingType type, MultipartFile file) {

		var prepared = prepare(type, file);
		var report = prepared.report();
		if (!report.isValid()) {
			auditRefused(type, report, report.getFileErrors() != null && !report.getFileErrors().isEmpty()
					? String.join("; ", report.getFileErrors())
					: String.format("%d of %d rows need fixing", countBad(report), report.getRowCount()));
			return report;
		}

		// With the second-person check off a file applies at once, so the officer must hold what each
		// part of a row needs on its own: the operation's own permission (checked by the request service)
		// and, because every row links accounts, the account-linking permission as well.
		if (!changeRequestService.isEnabled() && !WebUtil.hasPermission("ROLE_ADMIN")
				&& !WebUtil.hasPermission(SystemPermission.CORPORATE_ACCOUNTS_MANAGE.name())) {
			var refusal = String.format("Linking accounts needs the '%s' permission",
					SystemPermission.CORPORATE_ACCOUNTS_MANAGE.getDescription());
			auditRefused(type, report, refusal);
			return refused(report, refusal);
		}

		var rows = report.getRowCount();
		var displayName = String.format("%d %s client%s from %s", rows, type.noun(), rows == 1 ? "" : "s",
				report.getFileName());
		try {
			var response = changeRequestService.submit(type.operation(), null, null, displayName, prepared.payload());
			report.setResponseCode(response.getResponseCode());
			report.setResponseDescription(response.getResponseDescription());
			report.setRequestId(ResponseCodes.TRAN_PENDING_AUTHORIZATION.equals(response.getResponseCode())
					? response.getResourceId() : null);
			return report;
		} catch (ValidationException e) {
			// Queued: the request service has recorded the refusal and nothing was applied. Inline (check
			// off): rows apply one by one, so a failure can follow rows that DID land — the handler names
			// them and recorded each failed row on the trail; say so rather than imply nothing happened.
			return refused(report, changeRequestService.isEnabled() ? e.getMessage()
					: "Applied in part: " + e.getMessage());
		}
	}

	private record Prepared(BulkOnboardingReportDto report, Object payload) {
	}

	private Prepared prepare(BulkOnboardingType type, MultipartFile file) {

		var fileName = file == null || file.getOriginalFilename() == null ? "" : file.getOriginalFilename().trim();
		BulkFileReader.Sheet sheet;
		try {
			sheet = reader.read(file, columns(type));
		} catch (Exception e) {
			var report = BulkOnboardingReportDto.builder()
					.clientType(type.path())
					.fileName(fileName)
					.valid(false)
					.fileErrors(List.of(e instanceof ValidationException ? e.getMessage()
							: "The file could not be read"))
					.rows(List.of())
					.build();
			return new Prepared(refused(report, "The file cannot be used: " + report.getFileErrors().get(0)), null);
		}

		var accountCount = sheet.rows().stream()
				.mapToLong(row -> SEPARATORS.splitAsStream(row.get("accountNumbers").trim()).filter(n -> !n.isBlank()).count())
				.sum();
		if (accountCount > MAX_ACCOUNTS_PER_FILE) {
			var report = BulkOnboardingReportDto.builder()
					.clientType(type.path()).fileName(sheet.fileName()).rowCount(sheet.rows().size()).valid(false)
					.fileErrors(List.of(String.format("The file names %d accounts. One file may name at most %d: split it",
							accountCount, MAX_ACCOUNTS_PER_FILE)))
					.rows(List.of())
					.build();
			return new Prepared(refused(report, "The file cannot be used: " + report.getFileErrors().get(0)), null);
		}

		var reports = new ArrayList<BulkRowReportDto>();
		Object payload;
		if (type == BulkOnboardingType.INDIVIDUALS) {
			var rows = checkIndividuals(sheet, reports);
			payload = BulkIndividualOnboardingPayload.builder().fileName(sheet.fileName()).rows(rows).build();
		} else {
			var rows = checkCorporates(sheet, reports);
			payload = BulkCorporateOnboardingPayload.builder().fileName(sheet.fileName()).rows(rows).build();
		}

		var bad = reports.stream().filter(row -> !row.isOk()).count();
		var report = BulkOnboardingReportDto.builder()
				.clientType(type.path())
				.fileName(sheet.fileName())
				.rowCount(reports.size())
				.valid(bad == 0)
				.fileErrors(List.of())
				.rows(reports)
				.responseCode(bad == 0 ? ResponseCodes.SUCCESS : ResponseCodes.INVALID_REQUEST)
				.responseDescription(bad == 0
						? String.format("All %d rows passed the check.", reports.size())
						: String.format("%d of %d rows need fixing. Nothing has been submitted.", bad, reports.size()))
				.build();
		return new Prepared(report, payload);
	}

	// ------------------------------------------------------------------ individuals

	private List<BulkIndividualRowDto> checkIndividuals(BulkFileReader.Sheet sheet, List<BulkRowReportDto> reports) {

		var usernames = new HashMap<String, Integer>();
		var accounts = new HashMap<String, Integer>();
		var resolved = new HashMap<String, Integer>();
		var rows = new ArrayList<BulkIndividualRowDto>();
		for (var row : sheet.rows()) {
			var errors = new ArrayList<String>();

			var dto = new IndividualOnboardingDto();
			dto.setFirstName(row.get("firstName"));
			dto.setLastName(row.get("lastName"));
			dto.setEmail(row.get("email"));
			dto.setMsisdn(mobile(row.get("msisdn")));
			dto.setUsername(row.get("username"));
			dto.setTransactionConfirmationEnabled(yesNo(row.get("transactionConfirmation"), errors));
			errors.addAll(messages(validator.validate(dto), List.of("firstName", "lastName", "email", "msisdn",
					"username", "transactionConfirmationEnabled")));

			var username = dto.getUsername();
			if (!username.isBlank()) {
				var earlier = usernames.putIfAbsent(username.toLowerCase(Locale.ROOT), row.number());
				if (earlier != null) {
					errors.add(String.format("The username %s is also in row %d", username, earlier));
				} else if (!userService.isUsernameAvailable(username)) {
					errors.add(String.format("The username %s is already taken", username));
				} else {
					refusal(() -> pendingGuard.requireNotPending(username)).ifPresent(errors::add);
				}
			}

			var found = accounts(row, accounts, resolved, errors,
					answer -> personMatches(answer, dto.getFirstName(), dto.getLastName(), dto.getMsisdn()));
			var displayName = String.format("%s %s", dto.getFirstName(), dto.getLastName()).trim()
					+ (username.isBlank() ? "" : String.format(" (%s)", username));
			reports.add(BulkRowReportDto.builder().row(row.number()).displayName(displayName)
					.ok(errors.isEmpty()).errors(errors).accounts(found).build());
			rows.add(BulkIndividualRowDto.builder()
					.row(row.number())
					.firstName(dto.getFirstName())
					.lastName(dto.getLastName())
					.email(dto.getEmail())
					.msisdn(dto.getMsisdn())
					.username(username)
					.transactionConfirmationEnabled(dto.getTransactionConfirmationEnabled())
					.accounts(found)
					.build());
		}
		return rows;
	}

	/** Spaces and a leading '+' are how people write a mobile number; the profile stores digits. */
	private static String mobile(String value) {
		var digits = value.replaceAll("[\\s-]", "");
		return digits.startsWith("+") ? digits.substring(1) : digits;
	}

	/** Blank means yes: a code confirming each payment is the safe default, as on the onboarding form. */
	private static Boolean yesNo(String value, List<String> errors) {
		var answer = value.trim().toLowerCase(Locale.ROOT);
		if (answer.isEmpty() || Set.of("yes", "y", "true", "1", "on").contains(answer)) {
			return true;
		}
		if (Set.of("no", "n", "false", "0", "off").contains(answer)) {
			return false;
		}
		errors.add(String.format("Transaction confirmation must be yes or no, not \"%s\"", value));
		return null;
	}

	// ------------------------------------------------------------------ corporates

	private List<BulkCorporateRowDto> checkCorporates(BulkFileReader.Sheet sheet, List<BulkRowReportDto> reports) {

		var names = new HashMap<String, Integer>();
		var accounts = new HashMap<String, Integer>();
		var resolved = new HashMap<String, Integer>();
		var rows = new ArrayList<BulkCorporateRowDto>();
		for (var row : sheet.rows()) {
			var errors = new ArrayList<String>();

			var dto = BulkCorporateRowDto.builder()
					.row(row.number())
					.name(row.get("name"))
					.email(row.get("email"))
					.authType(authType(row.get("authType"), errors))
					.build();
			errors.addAll(messages(validator.validate(dto), List.of("name", "email", "authType")));

			var name = dto.getName();
			if (!name.isBlank()) {
				var earlier = names.putIfAbsent(name.toLowerCase(Locale.ROOT), row.number());
				if (earlier != null) {
					errors.add(String.format("The company %s is also in row %d", name, earlier));
				} else if (participantRepository.findFirstByNameAndParticipantType(name, ParticipantType.CORPORATE) != null) {
					errors.add(String.format("A corporate named %s already exists", name));
				} else {
					refusal(() -> pendingGuard.requireCorporateNameNotPending(name)).ifPresent(errors::add);
				}
			}

			var found = accounts(row, accounts, resolved, errors, answer -> companyMatches(answer, name));
			dto.setAccounts(found);
			reports.add(BulkRowReportDto.builder().row(row.number()).displayName(name)
					.ok(errors.isEmpty()).errors(errors).accounts(found).build());
			rows.add(dto);
		}
		return rows;
	}

	private static AuthType authType(String value, List<String> errors) {
		if (value.isBlank()) {
			return null; // reported by the @NotNull message
		}
		try {
			return AuthType.valueOf(value.trim().toUpperCase(Locale.ROOT));
		} catch (IllegalArgumentException e) {
			errors.add(String.format("Sign-off type must be %s, not \"%s\"",
					Arrays.stream(AuthType.values()).map(Enum::name).collect(Collectors.joining(", ")), value));
			return null;
		}
	}

	// ------------------------------------------------------------------ accounts

	/**
	 * The row's accounts, each confirmed by the bank as held by THIS client. Refuses a row with none, more
	 * than the limit, a malformed number, the same account twice, an account another row already names,
	 * one the bank does not know or names no holder for, one held by someone else, and one already linked
	 * to any client. Linking decides whose accounts a login can see and pay from, and with the second-
	 * person check off nobody else reads the file — so every doubt refuses; the client's Accounts screen
	 * is still there for the exception a person has checked by hand.
	 */
	private List<BulkAccountDto> accounts(BulkFileReader.Row row, Map<String, Integer> seen,
	                                      Map<String, Integer> resolved, List<String> errors,
	                                      java.util.function.Predicate<AccountInquiryResponseDto> heldByThisClient) {

		var cell = row.get("accountNumbers");
		if (cell.isBlank()) {
			errors.add("At least one account number is required");
			return List.of();
		}
		var numbers = new LinkedHashSet<String>();
		for (var number : SEPARATORS.split(cell.trim())) {
			if (!numbers.add(number)) {
				errors.add(String.format("The account %s is listed twice", number));
			}
		}
		if (numbers.size() > MAX_ACCOUNTS_PER_ROW) {
			errors.add(String.format("At most %d accounts per row", MAX_ACCOUNTS_PER_ROW));
			return List.of();
		}
		var found = new ArrayList<BulkAccountDto>();
		for (var number : numbers) {
			if (!ACCOUNT_NUMBER.matcher(number).matches()) {
				errors.add(String.format("\"%s\" is not an account number", number));
				continue;
			}
			var earlier = seen.putIfAbsent(number, row.number());
			if (earlier != null) {
				errors.add(String.format("The account %s is also in row %d", number, earlier));
				continue;
			}
			lookUp(number, row.number(), resolved, errors, heldByThisClient).ifPresent(found::add);
		}
		return found;
	}

	/** The same look-up the link-account screen makes, before anything is linked, held to a file's stricter rules. */
	private Optional<BulkAccountDto> lookUp(String typed, int rowNumber, Map<String, Integer> resolved,
	                                        List<String> errors,
	                                        java.util.function.Predicate<AccountInquiryResponseDto> heldByThisClient) {

		AccountInquiryResponseDto answer;
		try {
			answer = transactionService.getAccountDetailsForLinking(typed, null, Optional.empty());
		} catch (Exception e) {
			log.warn("Bank look-up of account {} failed during a bulk onboarding check: {}", typed, e.getMessage());
			errors.add(String.format("The bank could not be asked about the account %s. Try again", typed));
			return Optional.empty();
		}
		if (answer == null || !ResponseCodes.TRAN_SUCCESS.equals(answer.getResponseCode())) {
			errors.add(String.format("The bank does not know the account %s", typed));
			return Optional.empty();
		}
		// What is linked is the number the BANK returned (as the screen links it): a wallet can be found by
		// its mobile number, and linking the typed phone number would store the wrong thing.
		var number = Optional.ofNullable(answer.getAccountNumber()).map(String::trim).orElse("");
		var holder = String.join(" ", Optional.ofNullable(answer.getFirstName()).orElse(""),
				Optional.ofNullable(answer.getLastName()).orElse("")).trim();
		if (number.isEmpty() || holder.isEmpty()) {
			// Includes the stand-in answer some wallet numbers get while the bank's own look-up for them is
			// broken: it names no holder, so nothing here can say whose account it is.
			errors.add(String.format("The bank gave no holder for the account %s, so it cannot be linked from a "
					+ "file. Link it on the client's Accounts screen", typed));
			return Optional.empty();
		}
		var earlier = resolved.putIfAbsent(number, rowNumber);
		if (earlier != null && earlier != rowNumber) {
			errors.add(String.format("The account %s (%s at the bank) is also in row %d", typed, number, earlier));
			return Optional.empty();
		}
		if (earlier != null) {
			errors.add(String.format("The account %s (%s at the bank) is listed twice", typed, number));
			return Optional.empty();
		}
		if (!heldByThisClient.test(answer)) {
			errors.add(String.format("The bank's holder of the account %s is \"%s\", which does not match this "
					+ "client. Check the number, or link the account on the client's Accounts screen", typed, holder));
			return Optional.empty();
		}
		if (!clientAccountRepository.findAllByAccountNumber(number).isEmpty()) {
			errors.add(String.format("The account %s is already linked to another client. Link it on the "
					+ "client's Accounts screen if that is intended", typed));
			return Optional.empty();
		}
		return Optional.of(BulkAccountDto.builder()
				.accountNumber(number)
				.name(holder)
				.accountType(answer.getType())
				.currency(answer.getCurrency())
				.mobileNumber(answer.getMobileNumber())
				.build());
	}

	/**
	 * A person's account: the bank has the same mobile number (its last nine digits), or the same surname
	 * and at least one of the first names.
	 */
	static boolean personMatches(AccountInquiryResponseDto bank, String firstName, String lastName, String msisdn) {
		var bankMobile = digits(bank.getMobileNumber());
		var rowMobile = digits(msisdn);
		if (bankMobile.length() >= 9 && rowMobile.length() >= 9
				&& bankMobile.substring(bankMobile.length() - 9).equals(rowMobile.substring(rowMobile.length() - 9))) {
			return true;
		}
		var held = words(bank.getFirstName() + " " + bank.getLastName());
		var surname = words(lastName);
		var first = words(firstName);
		return !surname.isEmpty() && held.containsAll(surname) && first.stream().anyMatch(held::contains);
	}

	/** A company's account: the same name once case, punctuation and words like "(Pvt) Ltd" are set aside. */
	static boolean companyMatches(AccountInquiryResponseDto bank, String company) {
		var held = words(bank.getFirstName() + " " + bank.getLastName());
		var named = words(company);
		held.removeAll(COMPANY_NOISE);
		named.removeAll(COMPANY_NOISE);
		return !held.isEmpty() && !named.isEmpty() && (held.containsAll(named) || named.containsAll(held));
	}

	private static Set<String> words(String text) {
		var result = new java.util.HashSet<String>();
		if (text == null) {
			return result;
		}
		for (var word : text.toUpperCase(Locale.ROOT).split("[^A-Z0-9]+")) {
			if (!word.isBlank() && !"NULL".equals(word)) {
				result.add(word);
			}
		}
		return result;
	}

	private static String digits(String text) {
		return text == null ? "" : text.replaceAll("[^0-9]", "");
	}

	// ------------------------------------------------------------------ helpers

	private static List<Column> columns(BulkOnboardingType type) {
		return type == BulkOnboardingType.INDIVIDUALS ? INDIVIDUAL_COLUMNS : CORPORATE_COLUMNS;
	}

	/** Constraint messages in the column order, so the same file always reads the same way. */
	private static <T> List<String> messages(Set<ConstraintViolation<T>> violations, List<String> order) {
		return violations.stream()
				.sorted(Comparator.<ConstraintViolation<T>>comparingInt(v -> {
					var index = order.indexOf(v.getPropertyPath().toString());
					return index < 0 ? order.size() : index;
				}).thenComparing(ConstraintViolation::getMessage))
				.map(ConstraintViolation::getMessage)
				.distinct()
				.toList();
	}

	private interface Check {
		void run() throws ValidationException;
	}

	/** A refusal becomes the row's error; anything else is not the row's fault and is not dressed up as one. */
	private static Optional<String> refusal(Check check) {
		try {
			check.run();
			return Optional.empty();
		} catch (ValidationException e) {
			return Optional.ofNullable(e.getMessage());
		}
	}

	private static long countBad(BulkOnboardingReportDto report) {
		return report.getRows() == null ? 0 : report.getRows().stream().filter(row -> !row.isOk()).count();
	}

	private static BulkOnboardingReportDto refused(BulkOnboardingReportDto report, String why) {
		report.setResponseCode(ResponseCodes.INVALID_REQUEST);
		report.setResponseDescription(why);
		report.setRequestId(null);
		return report;
	}

	/** A refused file leaves a record: what was tried, by whom (captured by the publisher), and why not. */
	private void auditRefused(BulkOnboardingType type, BulkOnboardingReportDto report, String reason) {

		var details = new LinkedHashMap<String, Object>();
		details.put("operation", type.operation().name());
		details.put("fileName", report.getFileName());
		details.put("rows", report.getRowCount());
		details.put("rowsToFix", countBad(report));
		auditEventPublisher.publishDenied(AuditAction.ONBOARDING_REQUEST_INITIATED, reason, details);
	}
}
