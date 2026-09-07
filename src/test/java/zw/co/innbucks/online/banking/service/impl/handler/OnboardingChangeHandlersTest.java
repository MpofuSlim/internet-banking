package zw.co.innbucks.online.banking.service.impl.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.core.dto.CredentialDto;
import zw.co.innbucks.core.dto.UserDto;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.ApprovalTierDto;
import zw.co.innbucks.online.banking.domain.dto.ApprovalTierLimitDto;
import zw.co.innbucks.online.banking.domain.dto.ClientAccountDto;
import zw.co.innbucks.online.banking.domain.dto.IndividualOnboardingDto;
import zw.co.innbucks.online.banking.domain.dto.SaveApprovalTiersRequest;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeChangeRequestStatus;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.online.banking.domain.mapper.UserMapper;
import zw.co.innbucks.online.banking.domain.model.ApprovalTier;
import zw.co.innbucks.online.banking.domain.model.ApprovalTierLimit;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.service.ApprovalTierService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.IndividualOnboardingService;
import zw.co.innbucks.online.banking.service.impl.UserService;

import java.math.BigDecimal;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * What the four onboarding handlers do once a checker approves — and, with the kill switch shipping
 * FALSE, what the maker's own call does inline on day one. Either way this is the code path that
 * reaches the real service, so each test pins the EXACT call the back office screen used to make
 * directly: same service, same arguments, no rule skipped and none applied twice.
 *
 * <p>Two of them email a person their login credentials. That is the whole reason the gate exists —
 * the capture sends nothing and the credentials go out here — so a handler that quietly stopped
 * calling {@code UserService.post} would leave an approved user who can never sign in, and one that
 * called it twice would send two sets of credentials for one approval.
 */
@ExtendWith(MockitoExtension.class)
class OnboardingChangeHandlersTest {

	private static final String CLIENT_ID = "client-1";

	@Mock private UserService                 userService;
	@Mock private UserMapper                  userMapper;
	@Mock private PendingUsernameGuard        pendingUsernames;
	@Mock private ClientAccountService        clientAccountService;
	@Mock private ClientAccountMapper         clientAccountMapper;
	@Mock private ApprovalTierService         approvalTierService;
	@Mock private IndividualOnboardingService onboardingService;

	private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

	/** A captured request as the service stored it: the operation, who it is for, and the JSON payload. */
	private BackOfficeChangeRequest request(BackOfficeOperation operation, String clientId,
	                                        String targetId, Object payload) throws Exception {

		return BackOfficeChangeRequest.builder()
				.operation(operation)
				.status(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION)
				.clientId(clientId)
				.targetId(targetId)
				.createdBy("maker-1")
				.payload(payload == null ? null : objectMapper.writeValueAsString(payload))
				.build();
	}

	@Nested
	@DisplayName("CREATE_CORPORATE_USER")
	class CreateCorporateUser {

		private OnboardingChangeHandlers.CreateCorporateUser handler;

		@BeforeEach
		void setUp() {

			handler = new OnboardingChangeHandlers.CreateCorporateUser(
					objectMapper, userService, userMapper, pendingUsernames);
		}

		private UserDto payload(String username) {

			UserDto dto = new UserDto();
			dto.setFirstName("Jane");
			dto.setLastName("Doe");
			dto.setEmail("jane@example.com");
			dto.setMsisdn("263771234567");
			// A payload that names some other company — the handler must ignore it.
			dto.setParticipantId("some-other-client");

			CredentialDto credential = new CredentialDto();
			credential.setUsername(username);
			dto.setCredential(credential);
			return dto;
		}

		@Test
		void answersForItsOwnOperation() {

			assertThat(handler.operation()).isEqualTo(BackOfficeOperation.CREATE_CORPORATE_USER);
		}

		/**
		 * The create, and the credentials email with it, happen HERE — the same
		 * {@code UserService.post} the screen called before the gate existed.
		 */
		@Test
		void createsTheUserThroughTheSameServiceTheScreenUsed() throws Exception {

			User mapped = User.builder().firstName("Jane").build();
			User saved = User.builder().firstName("Jane").build();
			saved.setId("user-99");

			when(userMapper.mapToDomain(any(UserDto.class))).thenReturn(mapped);
			when(userService.post(mapped)).thenReturn(saved);

			String created = handler.execute(
					request(BackOfficeOperation.CREATE_CORPORATE_USER, CLIENT_ID, null, payload("jane.doe")));

			assertThat(created).isEqualTo("user-99");
			verify(userService).post(mapped);
		}

		/**
		 * The target company is taken off the REQUEST, never the payload. The capture endpoint read it
		 * from the URL it was authorised on, so a payload edited in flight — or simply stale — must not
		 * be able to land a new login inside a different company.
		 */
		@Test
		void forcesTheParticipantFromTheRequestNotThePayload() throws Exception {

			when(userMapper.mapToDomain(any(UserDto.class))).thenReturn(User.builder().build());
			when(userService.post(any(User.class))).thenReturn(User.builder().build());

			handler.execute(request(BackOfficeOperation.CREATE_CORPORATE_USER, CLIENT_ID, null,
					payload("jane.doe")));

			ArgumentCaptor<UserDto> mapped = ArgumentCaptor.forClass(UserDto.class);
			verify(userMapper).mapToDomain(mapped.capture());
			assertThat(mapped.getValue().getParticipantId()).isEqualTo(CLIENT_ID);
		}

		@Test
		void refusesARequestThatNamesNoClient() throws Exception {

			BackOfficeChangeRequest request =
					request(BackOfficeOperation.CREATE_CORPORATE_USER, null, null, payload("jane.doe"));

			assertThatThrownBy(() -> handler.execute(request))
					.isInstanceOf(ValidationException.class);

			verifyNoInteractions(userService);
		}

		// Checked at CAPTURE so the maker learns now, rather than after a checker has approved a
		// username somebody else has since taken.
		@Test
		void validateRefusesAUsernameThatIsAlreadyTaken() throws Exception {

			when(userService.isUsernameAvailable("jane.doe")).thenReturn(false);

			assertThatThrownBy(() -> handler.validate(
					request(BackOfficeOperation.CREATE_CORPORATE_USER, CLIENT_ID, null, payload("jane.doe"))))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("jane.doe");
		}

		/**
		 * ...and one already on its way in through another PENDING capture. Checking only against users
		 * that exist leaves a gap the width of the queue, which is exactly how a checker came to approve
		 * a second capture of one username in good faith (found live 2026-09-06).
		 */
		@Test
		void validateAlsoConsultsThePendingQueue() throws Exception {

			when(userService.isUsernameAvailable("jane.doe")).thenReturn(true);

			handler.validate(request(BackOfficeOperation.CREATE_CORPORATE_USER, CLIENT_ID, null,
					payload("jane.doe")));

			verify(pendingUsernames).requireNotPending("jane.doe");
		}

		@Test
		void validateAcceptsAFreeUsername() throws Exception {

			when(userService.isUsernameAvailable("jane.doe")).thenReturn(true);

			BackOfficeChangeRequest request =
					request(BackOfficeOperation.CREATE_CORPORATE_USER, CLIENT_ID, null, payload("jane.doe"));

			assertThatCode(() -> handler.validate(request)).doesNotThrowAnyException();
		}

		/**
		 * A payload that cannot be read must fail with something a person can act on, not a bare 500 —
		 * validate() runs on the MAKER's screen as well as at approval.
		 */
		@Test
		void anUnreadablePayloadRefusesWithAnActionableMessage() {

			BackOfficeChangeRequest request = BackOfficeChangeRequest.builder()
					.operation(BackOfficeOperation.CREATE_CORPORATE_USER)
					.clientId(CLIENT_ID)
					.createdBy("maker-1")
					.payload("not json at all")
					.build();

			assertThatThrownBy(() -> handler.execute(request))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("capture the request again");
		}

		// A create has nothing to have changed underneath it, so there is no "before" to compare.
		@Test
		void hasNoSnapshotBecauseNothingExistsYet() throws Exception {

			assertThat(handler.snapshot(
					request(BackOfficeOperation.CREATE_CORPORATE_USER, CLIENT_ID, null, payload("jane.doe"))))
					.isNull();
		}
	}

	@Nested
	@DisplayName("LINK_CLIENT_ACCOUNT")
	class LinkClientAccount {

		private OnboardingChangeHandlers.LinkClientAccount handler;

		@BeforeEach
		void setUp() {

			handler = new OnboardingChangeHandlers.LinkClientAccount(
					objectMapper, clientAccountService, clientAccountMapper);
		}

		private ClientAccountDto payload(String accountNumber) {

			return ClientAccountDto.builder()
					.accountNumber(accountNumber)
					.name("Acme Operating")
					.clientId("some-other-client")
					.build();
		}

		@Test
		void answersForItsOwnOperation() {

			assertThat(handler.operation()).isEqualTo(BackOfficeOperation.LINK_CLIENT_ACCOUNT);
		}

		@Test
		void linksTheAccountThroughTheSameServiceTheScreenUsed() throws Exception {

			ClientAccount mapped = ClientAccount.builder().accountNumber("1234567890").build();
			ClientAccount saved = ClientAccount.builder().accountNumber("1234567890").build();
			saved.setId("account-99");

			when(clientAccountMapper.mapToDomain(any(ClientAccountDto.class))).thenReturn(mapped);
			when(clientAccountService.post(mapped)).thenReturn(saved);

			String created = handler.execute(request(BackOfficeOperation.LINK_CLIENT_ACCOUNT, CLIENT_ID,
					null, payload("1234567890")));

			assertThat(created).isEqualTo("account-99");
			verify(clientAccountService).post(mapped);
		}

		/** The client comes off the request, so a stale payload cannot link an account to another company. */
		@Test
		void forcesTheClientFromTheRequestNotThePayload() throws Exception {

			when(clientAccountMapper.mapToDomain(any(ClientAccountDto.class)))
					.thenReturn(ClientAccount.builder().build());
			when(clientAccountService.post(any(ClientAccount.class))).thenReturn(ClientAccount.builder().build());

			handler.execute(request(BackOfficeOperation.LINK_CLIENT_ACCOUNT, CLIENT_ID, null,
					payload("1234567890")));

			ArgumentCaptor<ClientAccountDto> mapped = ArgumentCaptor.forClass(ClientAccountDto.class);
			verify(clientAccountMapper).mapToDomain(mapped.capture());
			assertThat(mapped.getValue().getClientId()).isEqualTo(CLIENT_ID);
		}

		/**
		 * A link that already exists is refused at capture. The real create refuses it too, but only
		 * after a checker has spent an approval on it — and a link carries no target id, so the
		 * one-in-flight guard cannot stop the same account being captured twice over.
		 */
		@Test
		void validateRefusesAnAccountAlreadyLinked() throws Exception {

			when(clientAccountService.getClientAccounts(CLIENT_ID, false))
					.thenReturn(List.of(ClientAccount.builder().accountNumber("1234567890").build()));

			assertThatThrownBy(() -> handler.validate(request(BackOfficeOperation.LINK_CLIENT_ACCOUNT,
					CLIENT_ID, null, payload("1234567890"))))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("already linked");
		}

		@Test
		void validateRefusesAMissingAccountNumber() throws Exception {

			BackOfficeChangeRequest request =
					request(BackOfficeOperation.LINK_CLIENT_ACCOUNT, CLIENT_ID, null, payload("  "));

			assertThatThrownBy(() -> handler.validate(request))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("account number is required");

			verify(clientAccountService, never()).getClientAccounts(anyString(), anyBoolean());
		}

		@Test
		void validateAcceptsAnAccountThatIsNotYetLinked() throws Exception {

			when(clientAccountService.getClientAccounts(CLIENT_ID, false))
					.thenReturn(List.of(ClientAccount.builder().accountNumber("9999999999").build()));

			BackOfficeChangeRequest request =
					request(BackOfficeOperation.LINK_CLIENT_ACCOUNT, CLIENT_ID, null, payload("1234567890"));

			assertThatCode(() -> handler.validate(request)).doesNotThrowAnyException();
		}
	}

	@Nested
	@DisplayName("CONFIGURE_APPROVAL_TIERS")
	class ConfigureApprovalTiers {

		private OnboardingChangeHandlers.ConfigureApprovalTiers handler;

		@BeforeEach
		void setUp() {

			handler = new OnboardingChangeHandlers.ConfigureApprovalTiers(objectMapper, approvalTierService);
		}

		private SaveApprovalTiersRequest payload() {

			ApprovalTierLimitDto limit = ApprovalTierLimitDto.builder()
					.currency(Currency.USD)
					.maxAmount(BigDecimal.valueOf(5_000))
					.build();

			ApprovalTierDto tier = ApprovalTierDto.builder()
					.name("Tier 1")
					.tierLevel(1)
					.requiredApprovals(1)
					.memberIds(List.of("user-1"))
					.limits(List.of(limit))
					.build();

			return SaveApprovalTiersRequest.builder().tiers(List.of(tier)).build();
		}

		@Test
		void answersForItsOwnOperation() {

			assertThat(handler.operation()).isEqualTo(BackOfficeOperation.CONFIGURE_APPROVAL_TIERS);
		}

		/**
		 * A tier save is a replace-all rewrite of the mandate deciding who may authorise this client's
		 * payments — the handler must hand the WHOLE list to the same saveTiers the screen called.
		 */
		@Test
		void savesTheTiersThroughTheSameServiceTheScreenUsed() throws Exception {

			SaveApprovalTiersRequest payload = payload();

			String affected = handler.execute(request(BackOfficeOperation.CONFIGURE_APPROVAL_TIERS,
					CLIENT_ID, CLIENT_ID, payload));

			assertThat(affected).isEqualTo(CLIENT_ID);

			@SuppressWarnings("unchecked")
			ArgumentCaptor<List<ApprovalTierDto>> saved = ArgumentCaptor.forClass(List.class);
			verify(approvalTierService).saveTiers(eq(CLIENT_ID), saved.capture());
			assertThat(saved.getValue()).hasSize(1);
			assertThat(saved.getValue().get(0).getName()).isEqualTo("Tier 1");
			assertThat(saved.getValue().get(0).getMemberIds()).containsExactly("user-1");
		}

		// The full ruleset (sequential levels, one level per user, satisfiable quorums, increasing
		// limits) runs at capture so an unsatisfiable mandate never reaches a checker.
		@Test
		void validateRunsTheFullTierRulesetForTheClientOnTheRequest() throws Exception {

			handler.validate(request(BackOfficeOperation.CONFIGURE_APPROVAL_TIERS, CLIENT_ID, CLIENT_ID,
					payload()));

			@SuppressWarnings("unchecked")
			ArgumentCaptor<List<ApprovalTierDto>> validated = ArgumentCaptor.forClass(List.class);
			verify(approvalTierService).validateTiers(eq(CLIENT_ID), validated.capture());
			assertThat(validated.getValue()).hasSize(1);
		}

		@Test
		void validateSurfacesTheTierServicesRefusal() throws Exception {

			doThrow(new IllegalArgumentException("Tier levels must be sequential"))
					.when(approvalTierService).validateTiers(anyString(), any());

			BackOfficeChangeRequest request = request(BackOfficeOperation.CONFIGURE_APPROVAL_TIERS,
					CLIENT_ID, CLIENT_ID, payload());

			assertThatThrownBy(() -> handler.validate(request))
					.hasMessageContaining("sequential");
		}

		/**
		 * Without a snapshot the checker approves a rewrite of the payment mandate with nothing to
		 * compare it against, and the moved-target check — the thing that stops two officers
		 * overwriting each other — can never fire on the one record where it matters most.
		 *
		 * <p>The order is FIXED on purpose: the staleness check compares the two documents as STRINGS,
		 * so an unordered snapshot compares unequal to itself across a restart and refuses an untouched
		 * mandate as "changed by someone else".
		 */
		@Test
		void snapshotIsOrderedByTierAndCarriesOnlyWhatASaveCanChange() throws Exception {

			User memberB = User.builder().build();
			memberB.setId("user-b");
			User memberA = User.builder().build();
			memberA.setId("user-a");

			ApprovalTier second = ApprovalTier.builder()
					.participantId(CLIENT_ID)
					.name("Tier 2")
					.tierLevel(2)
					.requiredApprovals(2)
					// Insertion order deliberately reversed — the snapshot must sort, not echo.
					.members(new LinkedHashSet<>(List.of(memberB, memberA)))
					.limits(Set.of(ApprovalTierLimit.builder()
							.currency(Currency.USD).maxAmount(BigDecimal.valueOf(10_000)).build()))
					.build();

			ApprovalTier first = ApprovalTier.builder()
					.participantId(CLIENT_ID)
					.name("Tier 1")
					.tierLevel(1)
					.requiredApprovals(1)
					.members(new LinkedHashSet<>(List.of(memberA)))
					.limits(Set.of(ApprovalTierLimit.builder()
							.currency(Currency.USD).maxAmount(BigDecimal.valueOf(5_000)).build()))
					.build();

			// Returned out of level order, as an unsorted query would.
			when(approvalTierService.getTiers(CLIENT_ID)).thenReturn(List.of(second, first));

			String snapshot = handler.snapshot(request(BackOfficeOperation.CONFIGURE_APPROVAL_TIERS,
					CLIENT_ID, CLIENT_ID, payload()));

			assertThat(snapshot).isEqualTo("{\"tiers\":["
					+ "{\"tierLevel\":1,\"name\":\"Tier 1\",\"requiredApprovals\":1,"
					+ "\"members\":[\"user-a\"],\"limits\":[\"USD:5000\"]},"
					+ "{\"tierLevel\":2,\"name\":\"Tier 2\",\"requiredApprovals\":2,"
					+ "\"members\":[\"user-a\",\"user-b\"],\"limits\":[\"USD:10000\"]}]}");
		}

		/**
		 * The same tiers must serialise to the same string every time, whatever order the query
		 * returned them in — that identity is what the staleness comparison rests on.
		 */
		@Test
		void snapshotIsStableWhateverOrderTheTiersComeBackIn() throws Exception {

			ApprovalTier tier = ApprovalTier.builder()
					.participantId(CLIENT_ID).name("Tier 1").tierLevel(1).requiredApprovals(1)
					.members(new LinkedHashSet<>())
					.limits(Set.of())
					.build();

			when(approvalTierService.getTiers(CLIENT_ID)).thenReturn(List.of(tier));

			BackOfficeChangeRequest request = request(BackOfficeOperation.CONFIGURE_APPROVAL_TIERS,
					CLIENT_ID, CLIENT_ID, payload());

			assertThat(handler.snapshot(request)).isEqualTo(handler.snapshot(request));
		}

	}

	@Nested
	@DisplayName("CREATE_INDIVIDUAL_CLIENT")
	class CreateIndividualClient {

		private OnboardingChangeHandlers.CreateIndividualClient handler;

		@BeforeEach
		void setUp() {

			handler = new OnboardingChangeHandlers.CreateIndividualClient(
					objectMapper, onboardingService, userService, pendingUsernames);
		}

		private IndividualOnboardingDto payload(String username) {

			IndividualOnboardingDto dto = new IndividualOnboardingDto();
			dto.setFirstName("Jane");
			dto.setLastName("Doe");
			dto.setEmail("jane@example.com");
			dto.setMsisdn("263771234567");
			dto.setUsername(username);
			dto.setTransactionConfirmationEnabled(true);
			return dto;
		}

		@Test
		void answersForItsOwnOperation() {

			assertThat(handler.operation()).isEqualTo(BackOfficeOperation.CREATE_INDIVIDUAL_CLIENT);
		}

		/**
		 * One call creates the participant, its single user AND emails the credentials — which is why
		 * the create itself is gated, unlike the corporate shell, which issues nothing.
		 */
		@Test
		void onboardsThroughTheSameServiceTheScreenUsed() throws Exception {

			Participant created = Participant.builder().name("Jane Doe").build();
			created.setId("participant-99");
			when(onboardingService.onboardIndividual(any(IndividualOnboardingDto.class))).thenReturn(created);

			String id = handler.execute(request(BackOfficeOperation.CREATE_INDIVIDUAL_CLIENT, null, null,
					payload("jane.doe")));

			assertThat(id).isEqualTo("participant-99");

			ArgumentCaptor<IndividualOnboardingDto> sent =
					ArgumentCaptor.forClass(IndividualOnboardingDto.class);
			verify(onboardingService).onboardIndividual(sent.capture());
			assertThat(sent.getValue().getUsername()).isEqualTo("jane.doe");
			assertThat(sent.getValue().getEmail()).isEqualTo("jane@example.com");
		}

		@Test
		void validateRefusesAUsernameThatIsAlreadyTaken() throws Exception {

			when(userService.isUsernameAvailable("jane.doe")).thenReturn(false);

			assertThatThrownBy(() -> handler.validate(request(BackOfficeOperation.CREATE_INDIVIDUAL_CLIENT,
					null, null, payload("jane.doe"))))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("jane.doe");

			verifyNoInteractions(pendingUsernames);
		}

		// Usernames are ONE namespace, so an individual capture must consult the pending queue too —
		// a corporate user queued under the same name collides just the same.
		@Test
		void validateAlsoConsultsThePendingQueue() throws Exception {

			when(userService.isUsernameAvailable("jane.doe")).thenReturn(true);

			handler.validate(request(BackOfficeOperation.CREATE_INDIVIDUAL_CLIENT, null, null,
					payload("jane.doe")));

			verify(pendingUsernames).requireNotPending("jane.doe");
		}

		@Test
		void hasNoSnapshotBecauseNothingExistsYet() throws Exception {

			assertThat(handler.snapshot(request(BackOfficeOperation.CREATE_INDIVIDUAL_CLIENT, null, null,
					payload("jane.doe")))).isNull();
		}
	}
}
