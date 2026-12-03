package zw.co.innbucks.online.banking.service.impl.handler;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.dto.ClientAccountDto;
import zw.co.innbucks.online.banking.domain.dto.IndividualOnboardingDto;
import zw.co.innbucks.online.banking.domain.dto.ParticipantDto;
import zw.co.innbucks.online.banking.domain.dto.bulk.BulkAccountDto;
import zw.co.innbucks.online.banking.domain.dto.bulk.BulkCorporateOnboardingPayload;
import zw.co.innbucks.online.banking.domain.dto.bulk.BulkCorporateRowDto;
import zw.co.innbucks.online.banking.domain.dto.bulk.BulkIndividualOnboardingPayload;
import zw.co.innbucks.online.banking.domain.dto.bulk.BulkIndividualRowDto;
import zw.co.innbucks.online.banking.domain.dto.bulk.BulkRowOutcomeDto;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeChangeRequestStatus;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.online.banking.domain.mapper.ParticipantMapper;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.repository.BackOfficeChangeRequestRepository;
import zw.co.innbucks.online.banking.repository.ClientAccountRepository;
import zw.co.innbucks.online.banking.repository.ParticipantRepository;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.IndividualOnboardingService;
import zw.co.innbucks.online.banking.service.ClientNotice;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.impl.ClientChangeNotices;
import zw.co.innbucks.online.banking.service.impl.UserService;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * What an approved file does. Each row is the single screens' own calls in the same order; each row
 * lands whole or not at all, in its own transaction; and the request keeps every row's outcome — a
 * file that half-landed must say exactly which half.
 */
@ExtendWith(MockitoExtension.class)
class BulkOnboardingChangeHandlersTest {

	@Mock private PlatformTransactionManager  transactionManager;
	@Mock private ClientChangeNotices clientNotices;
	@Mock private ClientAccountService        clientAccountService;
	@Mock private ClientAccountMapper         clientAccountMapper;
	@Mock private IndividualOnboardingService onboardingService;
	@Mock private UserService                 userService;
	@Mock private PendingUsernameGuard        pendingGuard;
	@Mock private ParticipantService          participantService;
	@Mock private ParticipantMapper           participantMapper;
	@Mock private ParticipantRepository       participantRepository;
	@Mock private AuditEventPublisher         auditEventPublisher;
	@Mock private ClientAccountRepository     clientAccountRepository;
	@Mock private BackOfficeChangeRequestRepository requestRepository;

	private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

	private BulkOnboardingChangeHandlers.BulkOnboardIndividuals individuals;
	private BulkOnboardingChangeHandlers.BulkOnboardCorporates  corporates;

	@BeforeEach
	void setUp() {
		individuals = new BulkOnboardingChangeHandlers.BulkOnboardIndividuals(objectMapper, transactionManager,
				clientAccountService, clientAccountMapper, clientAccountRepository, requestRepository,
				auditEventPublisher, onboardingService, userService, pendingGuard);
		corporates = new BulkOnboardingChangeHandlers.BulkOnboardCorporates(objectMapper, transactionManager,
				clientAccountService, clientAccountMapper, clientAccountRepository, requestRepository,
				auditEventPublisher, participantService, participantMapper, participantRepository, pendingGuard,
				clientNotices);
		lenient().when(clientAccountMapper.mapToDomain(any(ClientAccountDto.class))).thenReturn(new ClientAccount());
	}

	private static BulkAccountDto account(String number) {
		return BulkAccountDto.builder().accountNumber(number).name("Holder " + number).accountType("SAVINGS")
				.currency(Currency.USD).mobileNumber("263770000000").build();
	}

	private static BulkIndividualRowDto person(int row, String username, String... accounts) {
		return BulkIndividualRowDto.builder().row(row).firstName("First" + row).lastName("Last" + row)
				.email(username + "@example.com").msisdn("263771234567").username(username)
				.transactionConfirmationEnabled(true)
				.accounts(java.util.Arrays.stream(accounts).map(BulkOnboardingChangeHandlersTest::account).toList())
				.build();
	}

	private BackOfficeChangeRequest request(BackOfficeOperation operation, Object payload) throws Exception {
		return BackOfficeChangeRequest.builder()
				.operation(operation)
				.status(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION)
				.payload(objectMapper.writeValueAsString(payload))
				.build();
	}

	private static Participant participant(String id) {
		var participant = Participant.builder().name(id).build();
		participant.setId(id);
		return participant;
	}

	/** The outcome is an object, {"rows": [...]}, so the request mapper (which reads objects) can show it. */
	private List<BulkRowOutcomeDto> outcome(BackOfficeChangeRequest request) throws Exception {
		var rows = objectMapper.readTree(request.getOutcome()).get("rows");
		return objectMapper.readValue(rows.traverse(), new TypeReference<>() {
		});
	}

	@Nested
	@DisplayName("individuals")
	class Individuals {

		@Test
		@DisplayName("each row is the single onboarding, then its accounts — the first as the default")
		void appliesEveryRow() throws Exception {
			when(onboardingService.onboardIndividual(any())).thenReturn(participant("client-2"), participant("client-3"));
			var request = request(BackOfficeOperation.BULK_ONBOARD_INDIVIDUALS, BulkIndividualOnboardingPayload.builder()
					.fileName("f.csv").rows(List.of(person(2, "user.two", "1000000001", "1000000002"),
							person(3, "user.three", "1000000003"))).build());

			assertThat(individuals.execute(request)).isNull();

			var dto = ArgumentCaptor.forClass(IndividualOnboardingDto.class);
			verify(onboardingService, times(2)).onboardIndividual(dto.capture());
			assertThat(dto.getAllValues()).extracting(IndividualOnboardingDto::getUsername)
					.containsExactly("user.two", "user.three");
			var links = ArgumentCaptor.forClass(ClientAccountDto.class);
			verify(clientAccountMapper, times(3)).mapToDomain(links.capture());
			assertThat(links.getAllValues()).extracting(ClientAccountDto::getAccountNumber, ClientAccountDto::getClientId,
					ClientAccountDto::isDefaultAccount, ClientAccountDto::getName)
					.containsExactly(
							org.assertj.core.groups.Tuple.tuple("1000000001", "client-2", true, "Holder 1000000001"),
							org.assertj.core.groups.Tuple.tuple("1000000002", "client-2", false, "Holder 1000000002"),
							org.assertj.core.groups.Tuple.tuple("1000000003", "client-3", true, "Holder 1000000003"));
			verify(clientAccountService, times(3)).post(any());
			assertThat(outcome(request)).extracting(BulkRowOutcomeDto::isApplied, BulkRowOutcomeDto::getClientId)
					.containsExactly(org.assertj.core.groups.Tuple.tuple(true, "client-2"),
							org.assertj.core.groups.Tuple.tuple(true, "client-3"));
			verify(transactionManager, times(2)).commit(any());
			verify(transactionManager, never()).rollback(any());
		}

		@Test
		@DisplayName("a row that fails rolls back alone; the others land, and the request names the failed row")
		void aFailingRowIsReportedAndRolledBack() throws Exception {
			when(onboardingService.onboardIndividual(any()))
					.thenReturn(participant("client-2"))
					.thenAnswer(call -> {
						throw new ValidationException("The username user.three is already taken");
					})
					.thenReturn(participant("client-4"));
			var request = request(BackOfficeOperation.BULK_ONBOARD_INDIVIDUALS, BulkIndividualOnboardingPayload.builder()
					.fileName("f.csv").rows(List.of(person(2, "user.two", "1000000001"),
							person(3, "user.three", "1000000003"), person(4, "user.four", "1000000004"))).build());

			assertThatThrownBy(() -> individuals.execute(request))
					.isInstanceOf(ValidationException.class)
					.hasMessage("1 of 3 rows were not applied (the other rows were): row 3 (First3 Last3 (user.three)): "
							+ "The username user.three is already taken");

			assertThat(outcome(request)).extracting(BulkRowOutcomeDto::getRow, BulkRowOutcomeDto::isApplied)
					.containsExactly(org.assertj.core.groups.Tuple.tuple(2, true),
							org.assertj.core.groups.Tuple.tuple(3, false),
							org.assertj.core.groups.Tuple.tuple(4, true));
			verify(transactionManager, times(1)).rollback(any());
			verify(transactionManager, times(2)).commit(any());
		}

		@Test
		@DisplayName("an unexpected error is reported without its internals; the details go to the log")
		void unexpectedErrorsAreNotLeaked() throws Exception {
			when(onboardingService.onboardIndividual(any())).thenThrow(new IllegalStateException("SQL state 23505 ..."));
			var request = request(BackOfficeOperation.BULK_ONBOARD_INDIVIDUALS, BulkIndividualOnboardingPayload.builder()
					.rows(List.of(person(2, "user.two", "1000000001"))).build());

			assertThatThrownBy(() -> individuals.execute(request)).hasMessageNotContaining("SQL");
			assertThat(outcome(request)).singleElement()
					.satisfies(row -> assertThat(row.getMessage()).isEqualTo(
							"It could not be applied; the error is in the server log"));
		}

		@Test
		@DisplayName("at capture: a username taken since the check, or already pending, refuses the file")
		void validateRechecksUsernames() throws Exception {
			var request = request(BackOfficeOperation.BULK_ONBOARD_INDIVIDUALS, BulkIndividualOnboardingPayload.builder()
					.rows(List.of(person(2, "user.two", "1000000001"), person(3, "user.three", "1000000003"))).build());
			when(userService.isUsernameAvailable(anyString())).thenReturn(true, false);

			assertThatThrownBy(() -> individuals.validate(request))
					.hasMessage("Row 3: the username user.three is already taken");

			when(userService.isUsernameAvailable(anyString())).thenReturn(true);
			doThrow(new ValidationException("already awaiting approval")).when(pendingGuard).requireNotPending("user.two");
			assertThatThrownBy(() -> individuals.validate(request)).hasMessage("already awaiting approval");
		}

		@Test
		@DisplayName("a refusal arriving wrapped by a Spring proxy still reaches the officer, and the trail")
		void unwrapsProxiedRefusals() throws Exception {
			when(onboardingService.onboardIndividual(any())).thenThrow(new java.lang.reflect.UndeclaredThrowableException(
					new ValidationException("The username user.two is already taken")));
			var request = request(BackOfficeOperation.BULK_ONBOARD_INDIVIDUALS, BulkIndividualOnboardingPayload.builder()
					.rows(List.of(person(2, "user.two", "1000000001"))).build());

			assertThatThrownBy(() -> individuals.execute(request)).hasMessageEndingWith("The username user.two is already taken");
			assertThat(outcome(request)).singleElement()
					.satisfies(row -> assertThat(row.getMessage()).isEqualTo("The username user.two is already taken"));
			verify(auditEventPublisher).publishFailure(eq(AuditAction.BULK_ONBOARDING_ROW_FAILED),
					eq("The username user.two is already taken"), any());
		}

		@Test
		@DisplayName("an account linked elsewhere since the check refuses the row BEFORE the login (and its email) exists")
		void refusesLinkedAccountsBeforeCreatingTheLogin() throws Exception {
			when(clientAccountRepository.findAllByAccountNumber("1000000001")).thenReturn(List.of(new ClientAccount()));
			var request = request(BackOfficeOperation.BULK_ONBOARD_INDIVIDUALS, BulkIndividualOnboardingPayload.builder()
					.rows(List.of(person(2, "user.two", "1000000001"))).build());

			assertThatThrownBy(() -> individuals.execute(request))
					.hasMessageContaining("has been linked to another client since the file was checked");
			verify(onboardingService, never()).onboardIndividual(any());
		}

		@Test
		@DisplayName("a queued request's outcome is saved after every row, so an interrupted file still says what landed")
		void recordsProgressAfterEveryRow() throws Exception {
			when(onboardingService.onboardIndividual(any())).thenReturn(participant("client-2"), participant("client-3"));
			var request = request(BackOfficeOperation.BULK_ONBOARD_INDIVIDUALS, BulkIndividualOnboardingPayload.builder()
					.rows(List.of(person(2, "user.two", "1000000001"), person(3, "user.three", "1000000003"))).build());
			request.setId("request-1");

			individuals.execute(request);

			var saved = ArgumentCaptor.forClass(String.class);
			verify(requestRepository, times(2)).updateOutcome(eq("request-1"), saved.capture());
			assertThat(objectMapper.readTree(saved.getAllValues().get(0)).get("rows")).hasSize(1);
			assertThat(objectMapper.readTree(saved.getAllValues().get(1)).get("rows")).hasSize(2);
			var events = ArgumentCaptor.forClass(AuditEvent.class);
			verify(auditEventPublisher, times(2)).publish(events.capture());
			assertThat(events.getAllValues()).extracting(AuditEvent::getAction)
					.containsOnly(AuditAction.CLIENT_ACCOUNTS_LINKED);
		}

		@Test
		@DisplayName("a file request with no rows is refused at capture")
		void refusesAnEmptyFile() throws Exception {
			var request = request(BackOfficeOperation.BULK_ONBOARD_INDIVIDUALS, BulkIndividualOnboardingPayload.builder().build());

			assertThatThrownBy(() -> individuals.validate(request)).hasMessage("The file has no rows");
			assertThat(individuals.operation()).isEqualTo(BackOfficeOperation.BULK_ONBOARD_INDIVIDUALS);
		}
	}

	@Nested
	@DisplayName("corporates")
	class Corporates {

		private BulkCorporateRowDto company(int row, String name, String... accounts) {
			return BulkCorporateRowDto.builder().row(row).name(name).email("ops@example.com").authType(AuthType.TIERED)
					.accounts(java.util.Arrays.stream(accounts).map(BulkOnboardingChangeHandlersTest::account).toList())
					.build();
		}

		@Test
		@DisplayName("each row is the corporates screen's own create, then its accounts, and is recorded on the trail")
		void appliesEveryRow() throws Exception {
			var mapped = new Participant();
			when(participantMapper.mapToDomain(any(ParticipantDto.class))).thenReturn(mapped);
			when(participantService.post(mapped)).thenReturn(participant("corp-2"));
			var registered = ClientNotice.to("Acme (Pvt) Ltd", "Your company has been registered.", "ops@example.com");
			when(clientNotices.corporateRegistered(any(), any(), any())).thenReturn(registered);
			var request = request(BackOfficeOperation.BULK_ONBOARD_CORPORATES, BulkCorporateOnboardingPayload.builder()
					.rows(List.of(company(2, "Acme (Pvt) Ltd", "1000000001", "1000000002"))).build());

			assertThat(corporates.execute(request)).isNull();

			var dto = ArgumentCaptor.forClass(ParticipantDto.class);
			verify(participantMapper).mapToDomain(dto.capture());
			assertThat(dto.getValue().getName()).isEqualTo("Acme (Pvt) Ltd");
			assertThat(dto.getValue().getAuthType()).isEqualTo(AuthType.TIERED);
			assertThat(dto.getValue().getParticipantType()).isEqualTo(ParticipantType.CORPORATE);
			verify(clientAccountService, times(2)).post(any());
			var event = ArgumentCaptor.forClass(AuditEvent.class);
			verify(auditEventPublisher, times(2)).publish(event.capture());
			assertThat(event.getAllValues()).extracting(AuditEvent::getAction, AuditEvent::getResourceId)
					.containsExactly(org.assertj.core.groups.Tuple.tuple(AuditAction.CLIENT_ONBOARDED, "corp-2"),
							org.assertj.core.groups.Tuple.tuple(AuditAction.CLIENT_ACCOUNTS_LINKED, "corp-2"));
			assertThat(outcome(request)).singleElement().satisfies(row -> {
				assertThat(row.isApplied()).isTrue();
				assertThat(row.getClientId()).isEqualTo("corp-2");
			});
			// The company has no user yet, so this is the only email it gets — sent when its row commits.
			verify(clientNotices).corporateRegistered("Acme (Pvt) Ltd", "ops@example.com",
					List.of("1000000001", "1000000002"));
			verify(clientNotices).sendAfterCommit(List.of(registered));
		}

		@Test
		@DisplayName("at capture: an existing or pending company name refuses the file")
		void validateRechecksNames() throws Exception {
			var request = request(BackOfficeOperation.BULK_ONBOARD_CORPORATES, BulkCorporateOnboardingPayload.builder()
					.rows(List.of(company(2, "Acme (Pvt) Ltd", "1000000001"))).build());
			when(participantRepository.findFirstByNameAndParticipantType("Acme (Pvt) Ltd", ParticipantType.CORPORATE))
					.thenReturn(new Participant(), (Participant) null);

			assertThatThrownBy(() -> corporates.validate(request))
					.hasMessage("Row 2: a corporate named Acme (Pvt) Ltd already exists");

			doThrow(new ValidationException("already awaiting approval"))
					.when(pendingGuard).requireCorporateNameNotPending("Acme (Pvt) Ltd");
			assertThatThrownBy(() -> corporates.validate(request)).hasMessage("already awaiting approval");
			assertThat(corporates.operation()).isEqualTo(BackOfficeOperation.BULK_ONBOARD_CORPORATES);
		}

		@Test
		@DisplayName("more than ten failed rows are counted rather than all listed")
		void longFailureListsAreCut() throws Exception {
			when(participantMapper.mapToDomain(any(ParticipantDto.class))).thenReturn(new Participant());
			when(participantService.post(any())).thenAnswer(call -> {
				throw new ValidationException("Participant with name already exists");
			});
			var rows = java.util.stream.IntStream.rangeClosed(2, 13)
					.mapToObj(i -> company(i, "Co " + i, "100000000" + (i % 10))).toList();
			var request = request(BackOfficeOperation.BULK_ONBOARD_CORPORATES,
					BulkCorporateOnboardingPayload.builder().rows(rows).build());

			assertThatThrownBy(() -> corporates.execute(request))
					.hasMessageStartingWith("12 of 12 rows were not applied")
					.hasMessageEndingWith("; and 2 more");
			verify(auditEventPublisher, never()).publish(any());
			verify(auditEventPublisher, times(12)).publishFailure(eq(AuditAction.BULK_ONBOARDING_ROW_FAILED),
					eq("Participant with name already exists"), any());
			verify(clientNotices, never()).sendAfterCommit(any());
		}
	}
}
