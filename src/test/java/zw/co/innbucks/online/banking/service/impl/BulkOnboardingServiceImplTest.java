package zw.co.innbucks.online.banking.service.impl;

import jakarta.validation.Validation;
import org.dhatim.fastexcel.reader.ReadableWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.dto.AccountInquiryResponseDto;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.bulk.BulkCorporateOnboardingPayload;
import zw.co.innbucks.online.banking.domain.dto.bulk.BulkIndividualOnboardingPayload;
import zw.co.innbucks.online.banking.domain.dto.bulk.BulkRowReportDto;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.enums.BulkOnboardingType;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;
import zw.co.innbucks.online.banking.repository.ClientAccountRepository;
import zw.co.innbucks.online.banking.repository.ParticipantRepository;
import zw.co.innbucks.online.banking.service.BackOfficeChangeRequestService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.service.impl.bulk.BulkFileReader;
import zw.co.innbucks.online.banking.service.impl.handler.PendingUsernameGuard;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Bulk onboarding's check and submit. Each row is held to the single onboarding's own rules, every
 * problem on every row is reported at once (an officer fixing a file one error per upload would give
 * up), and nothing is submitted unless the whole file is clean.
 */
@ExtendWith(MockitoExtension.class)
class BulkOnboardingServiceImplTest {

	private static final String INDIVIDUAL_HEADER = "First name,Surname,Email,Mobile,Username,Transaction confirmation,Account numbers\n";
	private static final String CORPORATE_HEADER  = "Company name,Email,Sign-off type,Account numbers\n";

	@Mock private UserService                    userService;
	@Mock private PendingUsernameGuard           pendingGuard;
	@Mock private ParticipantRepository          participantRepository;
	@Mock private ClientAccountRepository        clientAccountRepository;
	@Mock private TransactionService             transactionService;
	@Mock private BackOfficeChangeRequestService changeRequestService;
	@Mock private AuditEventPublisher            auditEventPublisher;

	private BulkOnboardingServiceImpl service;

	@BeforeEach
	void setUp() {
		service = new BulkOnboardingServiceImpl(new BulkFileReader(),
				Validation.buildDefaultValidatorFactory().getValidator(), userService, pendingGuard,
				participantRepository, clientAccountRepository, transactionService, changeRequestService,
				auditEventPublisher);
		lenient().when(userService.isUsernameAvailable(anyString())).thenReturn(true);
		lenient().when(transactionService.getAccountDetailsForLinking(anyString(), isNull(), any()))
				.thenAnswer(call -> bank.getOrDefault(call.<String>getArgument(0),
						AccountInquiryResponseDto.builder().responseCode("014").responseDescription("Not found").build()));
		// who holds what, as the tests below use them
		holds("1000000001", "JANE", "MOYO", "263771234567");
		holds("1000000002", "JANE", "MOYO", "263771234567");
		holds("1000000003", "TOM", "NCUBE", "263771234568");
	}

	/** The bank stand-in: the accounts a test registers, each with its holder; any other number is unknown. */
	private final Map<String, AccountInquiryResponseDto> bank = new HashMap<>();

	private void holds(String number, String firstName, String lastName, String mobile) {
		holds(number, number, firstName, lastName, mobile);
	}

	/** {@code asked} is what the officer types; {@code number} is what the bank calls the account. */
	private void holds(String asked, String number, String firstName, String lastName, String mobile) {
		bank.put(asked, AccountInquiryResponseDto.builder()
				.responseCode("000").accountNumber(number).firstName(firstName).lastName(lastName)
				.type("SAVINGS").currency(Currency.USD).mobileNumber(mobile).build());
	}

	private static MockMultipartFile csv(String content) {
		return new MockMultipartFile("file", "clients.csv", "text/csv", content.getBytes(StandardCharsets.UTF_8));
	}

	private static BulkRowReportDto row(zw.co.innbucks.online.banking.domain.dto.bulk.BulkOnboardingReportDto report, int number) {
		return report.getRows().stream().filter(r -> r.getRow() == number).findFirst().orElseThrow();
	}

	@Nested
	@DisplayName("individuals")
	class Individuals {

		@Test
		@DisplayName("a clean file passes: every row ok, each account described by the bank, nothing submitted")
		void cleanFilePasses() {
			var report = service.check(BulkOnboardingType.INDIVIDUALS, csv(INDIVIDUAL_HEADER
					+ "Jane,Moyo,jane@example.com,+263 77 123 4567,jane.moyo,,1000000001;1000000002\n"
					+ "Tom,Ncube,tom@example.com,263771234568,tom.ncube,no,1000000003\n"));

			assertThat(report.isValid()).isTrue();
			assertThat(report.getResponseCode()).isEqualTo("00");
			assertThat(report.getRowCount()).isEqualTo(2);
			assertThat(row(report, 2).getDisplayName()).isEqualTo("Jane Moyo (jane.moyo)");
			assertThat(row(report, 2).getAccounts()).extracting("accountNumber", "name")
					.containsExactly(org.assertj.core.groups.Tuple.tuple("1000000001", "JANE MOYO"),
							org.assertj.core.groups.Tuple.tuple("1000000002", "JANE MOYO"));
			verify(changeRequestService, never()).isEnabled();
			verify(auditEventPublisher).publishSuccess(eq(AuditAction.BULK_ONBOARDING_FILE_CHECKED),
					eq("BulkOnboardingFile"), isNull(), anyMap());
		}

		@Test
		@DisplayName("every problem on a row is listed, not just the first")
		void listsEveryProblem() {
			var report = service.check(BulkOnboardingType.INDIVIDUALS, csv(INDIVIDUAL_HEADER
					+ "Jane,Moyo,not-an-email,12,jm,maybe,9999999999\n"));

			assertThat(report.isValid()).isFalse();
			assertThat(report.getResponseCode()).isEqualTo("06");
			assertThat(report.getResponseDescription()).isEqualTo("1 of 1 rows need fixing. Nothing has been submitted.");
			assertThat(row(report, 2).getErrors()).contains(
					"Invalid email format",
					"Mobile number must be 9 to 15 digits",
					"Username must be between 5 and 25 characters",
					"Transaction confirmation must be yes or no, not \"maybe\"",
					"The bank does not know the account 9999999999");
		}

		@Test
		@DisplayName("a username or account used twice in the file is refused on the later row, naming the earlier")
		void refusesDuplicatesWithinTheFile() {
			var report = service.check(BulkOnboardingType.INDIVIDUALS, csv(INDIVIDUAL_HEADER
					+ "Jane,Moyo,jane@example.com,263771234567,jane.moyo,yes,1000000001\n"
					+ "Jan,Moyo,jan@example.com,263771234568,JANE.MOYO,yes,1000000001\n"));

			assertThat(row(report, 2).isOk()).isTrue();
			assertThat(row(report, 3).getErrors()).containsExactly(
					"The username JANE.MOYO is also in row 2",
					"The account 1000000001 is also in row 2");
		}

		@Test
		@DisplayName("a username already taken, or already waiting in another request, is refused")
		void refusesTakenAndPendingUsernames() throws Exception {
			holds("1000000004", "A", "ONE", "263771230001");
			holds("1000000005", "B", "TWO", "263771230002");
			when(userService.isUsernameAvailable("taken.one")).thenReturn(false);
			doThrow(new ValidationException("A request to create the user queued.one is already awaiting approval"))
					.when(pendingGuard).requireNotPending("queued.one");

			var report = service.check(BulkOnboardingType.INDIVIDUALS, csv(INDIVIDUAL_HEADER
					+ "A,One,a@example.com,263771230001,taken.one,,1000000004\n"
					+ "B,Two,b@example.com,263771230002,queued.one,,1000000005\n"));

			assertThat(row(report, 2).getErrors()).containsExactly("The username taken.one is already taken");
			assertThat(row(report, 3).getErrors()).containsExactly(
					"A request to create the user queued.one is already awaiting approval");
		}

		@Test
		@DisplayName("accounts: at least one, at most five, well-formed, and the bank must be reachable")
		void accountRules() {
			holds("1000000007", "C", "THREE", "263771234569");
			// doThrow, not when(): stubbing through when() would run the bank stand-in's answer with a null number
			doThrow(new RuntimeException("connect timed out"))
					.when(transactionService).getAccountDetailsForLinking(eq("1000000009"), isNull(), any());

			var report = service.check(BulkOnboardingType.INDIVIDUALS, csv(INDIVIDUAL_HEADER
					+ "A,One,a@example.com,263771234567,user.one,,\n"
					+ "B,Two,b@example.com,263771234568,user.two,,1000000001;1000000002;1000000003;1000000004;1000000005;1000000006\n"
					+ "C,Three,c@example.com,263771234569,user.three,,1000000007 1000000007 ab\n"
					+ "D,Four,d@example.com,263771234560,user.four,,1000000009\n"));

			assertThat(row(report, 2).getErrors()).containsExactly("At least one account number is required");
			assertThat(row(report, 3).getErrors()).containsExactly("At most 5 accounts per row");
			assertThat(row(report, 4).getErrors()).containsExactly(
					"The account 1000000007 is listed twice", "\"ab\" is not an account number");
			assertThat(row(report, 5).getErrors()).containsExactly(
					"The bank could not be asked about the account 1000000009. Try again");
		}
	}

	@Nested
	@DisplayName("whose account it is")
	class Ownership {

		@Test
		@DisplayName("an account held by someone else is refused, naming the bank's holder")
		void refusesSomeoneElsesAccount() {
			holds("1000000020", "PETER", "SIBANDA", "263779999999");

			var report = service.check(BulkOnboardingType.INDIVIDUALS, csv(INDIVIDUAL_HEADER
					+ "Jane,Moyo,jane@example.com,263771234567,jane.moyo,,1000000020\n"));

			assertThat(row(report, 2).getErrors()).singleElement().asString()
					.contains("holder of the account 1000000020 is \"PETER SIBANDA\"")
					.contains("does not match this client");
		}

		@Test
		@DisplayName("the same surname and a first name is enough, even with a different mobile number")
		void namesMatchWithoutTheMobile() {
			holds("1000000021", "JANE TENDAI", "MOYO", "263770000000");

			var report = service.check(BulkOnboardingType.INDIVIDUALS, csv(INDIVIDUAL_HEADER
					+ "Jane,Moyo,jane@example.com,263771234567,jane.moyo,,1000000021\n"));

			assertThat(report.isValid()).isTrue();
		}

		@Test
		@DisplayName("an account already linked to any client is refused — that is a screen decision, not a file's")
		void refusesAnAccountLinkedElsewhere() {
			when(clientAccountRepository.findAllByAccountNumber("1000000001")).thenReturn(List.of(new ClientAccount()));

			var report = service.check(BulkOnboardingType.INDIVIDUALS, csv(INDIVIDUAL_HEADER
					+ "Jane,Moyo,jane@example.com,263771234567,jane.moyo,,1000000001\n"));

			assertThat(row(report, 2).getErrors()).singleElement().asString()
					.contains("already linked to another client");
		}

		@Test
		@DisplayName("an answer naming no holder (the stand-in some wallets get) is refused")
		void refusesAnAccountWithNoHolder() {
			holds("2000000001", "", "", "263771234567");

			var report = service.check(BulkOnboardingType.INDIVIDUALS, csv(INDIVIDUAL_HEADER
					+ "Jane,Moyo,jane@example.com,263771234567,jane.moyo,,2000000001\n"));

			assertThat(row(report, 2).getErrors()).singleElement().asString()
					.contains("gave no holder for the account 2000000001");
		}

		@Test
		@DisplayName("the number linked is the bank's (a wallet found by its mobile), and duplicates are caught on it")
		void linksTheBanksNumber() throws Exception {
			holds("263771234567", "2001000002", "JANE", "MOYO", "263771234567");
			holds("2001000002", "2001000002", "JANE", "MOYO", "263771234567");

			var report = service.check(BulkOnboardingType.INDIVIDUALS, csv(INDIVIDUAL_HEADER
					+ "Jane,Moyo,jane@example.com,263771234567,jane.moyo,,263771234567\n"
					+ "Jan,Moyo,jan@example.com,263771234567,jan.moyo,,2001000002\n"));

			assertThat(row(report, 2).getAccounts()).singleElement()
					.satisfies(account -> assertThat(account.getAccountNumber()).isEqualTo("2001000002"));
			assertThat(row(report, 3).getErrors()).singleElement().asString()
					.isEqualTo("The account 2001000002 (2001000002 at the bank) is also in row 2");
		}

		@Test
		@DisplayName("a company's account matches once '(Pvt) Ltd' and punctuation are set aside, and not otherwise")
		void companyNames() {
			assertThat(BulkOnboardingServiceImpl.companyMatches(answer("KOPJE HARDWARE PRIVATE LIMITED"),
					"Kopje Hardware (Pvt) Ltd")).isTrue();
			assertThat(BulkOnboardingServiceImpl.companyMatches(answer("KOPJE HARDWARE"), "Kopje Motors")).isFalse();
			assertThat(BulkOnboardingServiceImpl.companyMatches(answer("PVT LTD"), "Ltd")).isFalse();
		}

		private AccountInquiryResponseDto answer(String holder) {
			return AccountInquiryResponseDto.builder().firstName(holder).build();
		}

		@Test
		@DisplayName("a file naming more than 300 accounts is refused before any look-up")
		void capsAccountsPerFile() {
			var file = new StringBuilder(INDIVIDUAL_HEADER);
			for (int i = 0; i < 61; i++) {
				file.append(String.format("P,%d,p%d@example.com,26377%07d,person.%d,,1;2;3;4;5\n", i, i, i, i));
			}

			var report = service.check(BulkOnboardingType.INDIVIDUALS, csv(file.toString()));

			assertThat(report.getFileErrors()).singleElement().asString().contains("305 accounts");
			verify(transactionService, never()).getAccountDetailsForLinking(anyString(), any(), any());
		}
	}

	@Nested
	@DisplayName("corporates")
	class Corporates {

		@Test
		@DisplayName("a clean file passes, with the sign-off type read in any case")
		void cleanFilePasses() {
			holds("1000000009", "ACME (PRIVATE) LIMITED", "", "263770000009");
			var report = service.check(BulkOnboardingType.CORPORATES, csv(CORPORATE_HEADER
					+ "Acme (Pvt) Ltd,ops@acme.example,tiered,1000000009\n"));

			assertThat(report.isValid()).isTrue();
			assertThat(row(report, 2).getDisplayName()).isEqualTo("Acme (Pvt) Ltd");
		}

		@Test
		@DisplayName("an existing, repeated or pending company name, and a bad sign-off type, are refused")
		void refusesBadRows() throws Exception {
			holds("1000000011", "OLD CO", "", "1");
			holds("1000000012", "NEW CO", "", "2");
			holds("1000000013", "NEW CO", "", "3");
			holds("1000000014", "QUEUED CO", "", "4");
			when(participantRepository.findFirstByNameAndParticipantType("Old Co", ParticipantType.CORPORATE))
					.thenReturn(new Participant());
			// lenient: the guard is asked about every new name, and only this one is pending
			lenient().doThrow(new ValidationException("A file onboarding the corporate Queued Co is already awaiting approval"))
					.when(pendingGuard).requireCorporateNameNotPending("Queued Co");

			var report = service.check(BulkOnboardingType.CORPORATES, csv(CORPORATE_HEADER
					+ "Old Co,a@old.example,SIMPLE,1000000011\n"
					+ "New Co,b@new.example,SOMETIMES,1000000012\n"
					+ "new co,c@new.example,,1000000013\n"
					+ "Queued Co,d@q.example,BASIC,1000000014\n"));

			assertThat(row(report, 2).getErrors()).containsExactly("A corporate named Old Co already exists");
			assertThat(row(report, 3).getErrors()).containsExactly(
					"Sign-off type must be SIMPLE, BASIC, EXTENDED, TIERED, not \"SOMETIMES\"",
					"Sign-off type is required (SIMPLE, BASIC, EXTENDED or TIERED)");
			assertThat(row(report, 4).getErrors()).containsExactly(
					"Sign-off type is required (SIMPLE, BASIC, EXTENDED or TIERED)",
					"The company new co is also in row 3");
			assertThat(row(report, 5).getErrors()).containsExactly(
					"A file onboarding the corporate Queued Co is already awaiting approval");
		}
	}

	@Nested
	@DisplayName("submit")
	class Submit {

		private static final String CLEAN = INDIVIDUAL_HEADER
				+ "Jane,Moyo,jane@example.com,263771234567,jane.moyo,,1000000001\n"
				+ "Tom,Ncube,tom@example.com,263771234568,tom.ncube,no,1000000003\n";

		@Test
		@DisplayName("a clean file becomes ONE request carrying every row, with each account as the bank described it")
		void submitsOneRequest() throws Exception {
			when(changeRequestService.isEnabled()).thenReturn(true);
			when(changeRequestService.submit(any(), any(), any(), anyString(), any())).thenReturn(ActionResponseDto.builder()
					.responseCode("003").responseDescription("Submitted for approval").resourceId("request-1").build());

			var report = service.submit(BulkOnboardingType.INDIVIDUALS, csv(CLEAN));

			assertThat(report.getResponseCode()).isEqualTo("003");
			assertThat(report.getRequestId()).isEqualTo("request-1");
			var payload = ArgumentCaptor.forClass(Object.class);
			verify(changeRequestService).submit(eq(BackOfficeOperation.BULK_ONBOARD_INDIVIDUALS), isNull(), isNull(),
					eq("2 individual clients from clients.csv"), payload.capture());
			var rows = ((BulkIndividualOnboardingPayload) payload.getValue()).getRows();
			assertThat(rows).extracting("username").containsExactly("jane.moyo", "tom.ncube");
			assertThat(rows.get(0).getTransactionConfirmationEnabled()).isTrue();
			assertThat(rows.get(1).getTransactionConfirmationEnabled()).isFalse();
			assertThat(rows.get(0).getAccounts()).singleElement()
					.satisfies(account -> assertThat(account.getName()).isEqualTo("JANE MOYO"));
		}

		@Test
		@DisplayName("a file with a bad row is not submitted, and the refusal is on the audit trail")
		void refusesABadFile() throws Exception {
			var report = service.submit(BulkOnboardingType.INDIVIDUALS, csv(INDIVIDUAL_HEADER
					+ "Jane,Moyo,bad,263771234567,jane.moyo,,1000000001\n"));

			assertThat(report.getResponseCode()).isEqualTo("06");
			verify(changeRequestService, never()).submit(any(), any(), any(), anyString(), any());
			verify(auditEventPublisher).publishDenied(eq(AuditAction.ONBOARDING_REQUEST_INITIATED),
					eq("1 of 1 rows need fixing"), anyMap());
		}

		@Test
		@DisplayName("a file that cannot be read is refused with the reason, and audited")
		void refusesAnUnreadableFile() {
			var report = service.submit(BulkOnboardingType.CORPORATES, csv("Company,Branch\nA,B\n"));

			assertThat(report.isValid()).isFalse();
			assertThat(report.getFileErrors()).singleElement().asString().contains("Unknown column \"Branch\"");
			assertThat(report.getResponseDescription()).startsWith("The file cannot be used:");
			verify(auditEventPublisher).publishDenied(eq(AuditAction.ONBOARDING_REQUEST_INITIATED), anyString(), anyMap());
		}

		@Test
		@DisplayName("with the second-person check off, linking accounts needs its own permission")
		void directModeNeedsTheAccountsPermission() throws Exception {
			when(changeRequestService.isEnabled()).thenReturn(false);
			try (MockedStatic<WebUtil> web = mockStatic(WebUtil.class)) {
				web.when(() -> WebUtil.hasPermission(anyString())).thenReturn(false);

				var report = service.submit(BulkOnboardingType.INDIVIDUALS, csv(CLEAN));

				assertThat(report.getResponseCode()).isEqualTo("06");
				assertThat(report.getResponseDescription()).startsWith("Linking accounts needs the");
			}
			verify(changeRequestService, never()).submit(any(), any(), any(), anyString(), any());
		}

		@Test
		@DisplayName("a refusal from the request service comes back on the report, not as an error page")
		void reportsTheRequestServicesRefusal() throws Exception {
			holds("1000000009", "ACME", "", "9");
			when(changeRequestService.isEnabled()).thenReturn(true);
			when(changeRequestService.submit(any(), any(), any(), anyString(), any()))
					.thenThrow(new ValidationException("Row 2: the username jane.moyo is already taken"));

			var report = service.submit(BulkOnboardingType.CORPORATES, csv(CORPORATE_HEADER
					+ "Acme (Pvt) Ltd,ops@acme.example,SIMPLE,1000000009\n"));

			assertThat(report.getResponseCode()).isEqualTo("06");
			assertThat(report.getResponseDescription()).isEqualTo("Row 2: the username jane.moyo is already taken");
			assertThat(report.getRequestId()).isNull();
		}

		@Test
		@DisplayName("corporates submit as BULK_ONBOARD_CORPORATES with their rows")
		void submitsCorporates() throws Exception {
			holds("1000000009", "ACME", "", "9");
			when(changeRequestService.isEnabled()).thenReturn(true);
			when(changeRequestService.submit(any(), any(), any(), anyString(), any())).thenReturn(ActionResponseDto.builder()
					.responseCode("003").resourceId("request-2").build());

			service.submit(BulkOnboardingType.CORPORATES, csv(CORPORATE_HEADER + "Acme (Pvt) Ltd,ops@acme.example,BASIC,1000000009\n"));

			var payload = ArgumentCaptor.forClass(Object.class);
			verify(changeRequestService).submit(eq(BackOfficeOperation.BULK_ONBOARD_CORPORATES), isNull(), isNull(),
					eq("1 corporate client from clients.csv"), payload.capture());
			assertThat(((BulkCorporateOnboardingPayload) payload.getValue()).getRows()).singleElement()
					.satisfies(row -> assertThat(row.getAuthType()).isEqualTo(AuthType.BASIC));
		}
	}

	@Nested
	@DisplayName("templates")
	class Templates {

		@Test
		@DisplayName("the CSV template is the header row, marked as UTF-8 for Excel")
		void csvTemplate() {
			var text = new String(service.template(BulkOnboardingType.CORPORATES, "csv"), StandardCharsets.UTF_8);

			assertThat(text).isEqualTo("﻿Company name,Email,Sign-off type,Account numbers\r\n");
		}

		@Test
		@DisplayName("the .xlsx template has the header on its first sheet and instructions on the second, and reads back")
		void xlsxTemplate() throws Exception {
			var bytes = service.template(BulkOnboardingType.INDIVIDUALS, "xlsx");

			try (var workbook = new ReadableWorkbook(new ByteArrayInputStream(bytes))) {
				var header = workbook.getFirstSheet().read().get(0);
				assertThat(header.getCellAsString(0)).contains("First name");
				assertThat(header.getCellAsString(6)).contains("Account numbers");
				assertThat(workbook.getSheets().count()).isEqualTo(2);
			}
			// and an officer's filled-in copy of it is read by the same reader as the CSV
			var empty = new MockMultipartFile("file", "t.xlsx", null, bytes);
			var report = service.check(BulkOnboardingType.INDIVIDUALS, empty);
			assertThat(report.getFileErrors()).singleElement().asString().contains("no rows under the header");
		}
	}
}
