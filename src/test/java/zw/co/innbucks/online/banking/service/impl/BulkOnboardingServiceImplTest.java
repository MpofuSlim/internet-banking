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
import zw.co.innbucks.online.banking.repository.ParticipantRepository;
import zw.co.innbucks.online.banking.service.BackOfficeChangeRequestService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.service.impl.bulk.BulkFileReader;
import zw.co.innbucks.online.banking.service.impl.handler.PendingUsernameGuard;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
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
	@Mock private TransactionService             transactionService;
	@Mock private BackOfficeChangeRequestService changeRequestService;
	@Mock private AuditEventPublisher            auditEventPublisher;

	private BulkOnboardingServiceImpl service;

	@BeforeEach
	void setUp() {
		service = new BulkOnboardingServiceImpl(new BulkFileReader(),
				Validation.buildDefaultValidatorFactory().getValidator(), userService, pendingGuard,
				participantRepository, transactionService, changeRequestService, auditEventPublisher);
		lenient().when(userService.isUsernameAvailable(anyString())).thenReturn(true);
		lenient().when(transactionService.getAccountDetailsForLinking(anyString(), isNull(), any()))
				.thenAnswer(call -> bankKnows(call.getArgument(0)));
	}

	/** The bank stand-in: every account starting "100" exists, held by "Holder <number>". */
	private static AccountInquiryResponseDto bankKnows(String number) {
		if (!number.startsWith("100")) {
			return AccountInquiryResponseDto.builder().responseCode("014").responseDescription("Not found").build();
		}
		return AccountInquiryResponseDto.builder()
				.responseCode("000")
				.accountNumber(number)
				.firstName("Holder")
				.lastName(number)
				.type("SAVINGS")
				.currency(Currency.USD)
				.mobileNumber("263770000000")
				.build();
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
					.containsExactly(org.assertj.core.groups.Tuple.tuple("1000000001", "Holder 1000000001"),
							org.assertj.core.groups.Tuple.tuple("1000000002", "Holder 1000000002"));
			verify(changeRequestService, never()).isEnabled();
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
			when(userService.isUsernameAvailable("taken.one")).thenReturn(false);
			doThrow(new ValidationException("A request to create the user queued.one is already awaiting approval"))
					.when(pendingGuard).requireNotPending("queued.one");

			var report = service.check(BulkOnboardingType.INDIVIDUALS, csv(INDIVIDUAL_HEADER
					+ "A,One,a@example.com,263771234567,taken.one,,1000000001\n"
					+ "B,Two,b@example.com,263771234568,queued.one,,1000000002\n"));

			assertThat(row(report, 2).getErrors()).containsExactly("The username taken.one is already taken");
			assertThat(row(report, 3).getErrors()).containsExactly(
					"A request to create the user queued.one is already awaiting approval");
		}

		@Test
		@DisplayName("accounts: at least one, at most five, well-formed, and the bank must be reachable")
		void accountRules() {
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
	@DisplayName("corporates")
	class Corporates {

		@Test
		@DisplayName("a clean file passes, with the sign-off type read in any case")
		void cleanFilePasses() {
			var report = service.check(BulkOnboardingType.CORPORATES, csv(CORPORATE_HEADER
					+ "Acme (Pvt) Ltd,ops@acme.example,tiered,1000000001\n"));

			assertThat(report.isValid()).isTrue();
			assertThat(row(report, 2).getDisplayName()).isEqualTo("Acme (Pvt) Ltd");
		}

		@Test
		@DisplayName("an existing, repeated or pending company name, and a bad sign-off type, are refused")
		void refusesBadRows() throws Exception {
			when(participantRepository.findFirstByNameAndParticipantType("Old Co", ParticipantType.CORPORATE))
					.thenReturn(new Participant());
			// lenient: the guard is asked about every new name, and only this one is pending
			lenient().doThrow(new ValidationException("A file onboarding the corporate Queued Co is already awaiting approval"))
					.when(pendingGuard).requireCorporateNameNotPending("Queued Co");

			var report = service.check(BulkOnboardingType.CORPORATES, csv(CORPORATE_HEADER
					+ "Old Co,a@old.example,SIMPLE,1000000001\n"
					+ "New Co,b@new.example,SOMETIMES,1000000002\n"
					+ "new co,c@new.example,,1000000003\n"
					+ "Queued Co,d@q.example,BASIC,1000000004\n"));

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
				+ "Tom,Ncube,tom@example.com,263771234568,tom.ncube,no,1000000002\n";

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
					.satisfies(account -> assertThat(account.getName()).isEqualTo("Holder 1000000001"));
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
			when(changeRequestService.isEnabled()).thenReturn(true);
			when(changeRequestService.submit(any(), any(), any(), anyString(), any()))
					.thenThrow(new ValidationException("Row 2: the username jane.moyo is already taken"));

			var report = service.submit(BulkOnboardingType.CORPORATES, csv(CORPORATE_HEADER
					+ "Acme (Pvt) Ltd,ops@acme.example,SIMPLE,1000000001\n"));

			assertThat(report.getResponseCode()).isEqualTo("06");
			assertThat(report.getResponseDescription()).isEqualTo("Row 2: the username jane.moyo is already taken");
			assertThat(report.getRequestId()).isNull();
		}

		@Test
		@DisplayName("corporates submit as BULK_ONBOARD_CORPORATES with their rows")
		void submitsCorporates() throws Exception {
			when(changeRequestService.isEnabled()).thenReturn(true);
			when(changeRequestService.submit(any(), any(), any(), anyString(), any())).thenReturn(ActionResponseDto.builder()
					.responseCode("003").resourceId("request-2").build());

			service.submit(BulkOnboardingType.CORPORATES, csv(CORPORATE_HEADER + "Acme (Pvt) Ltd,ops@acme.example,BASIC,1000000001\n"));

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
