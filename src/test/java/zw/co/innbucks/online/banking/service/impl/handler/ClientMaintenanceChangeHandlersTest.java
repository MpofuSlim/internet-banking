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
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.StatusUpdateDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateClientDetailsDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateUserDetailsDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateUserPermissionsDto;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeChangeRequestStatus;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.enums.Status;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;
import zw.co.innbucks.online.banking.domain.model.Credential;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ClientConversionService;
import zw.co.innbucks.online.banking.service.IndividualProfileService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.impl.UserService;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The nine maintenance handlers — what happens to a client that already exists once a checker
 * approves, and, while the kill switch ships FALSE, what the maker's own call does inline today.
 * Each test pins the EXACT service call the back office screen made on 1.2.8, because the whole
 * design of this gate is that it changes WHEN that call happens and nothing else: a handler that
 * reimplemented any part of it would drop the rules and the audit record that came with it.
 *
 * <p>The snapshots get the same attention. Each is BOTH the "before" side of the checker's diff and
 * the document the service re-compares before applying, and that comparison is a raw STRING equals —
 * so a snapshot whose key order is not fixed compares unequal to itself across a restart or between
 * two nodes, and refuses an untouched record as "changed by someone else".
 */
@ExtendWith(MockitoExtension.class)
class ClientMaintenanceChangeHandlersTest {

	private static final String CLIENT_ID = "client-1";
	private static final String USER_ID   = "user-1";

	@Mock private ParticipantService       participantService;
	@Mock private UserService              userService;
	@Mock private ClientAccountService     clientAccountService;
	@Mock private ClientConversionService  conversionService;
	@Mock private IndividualProfileService individualProfileService;

	private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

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

	private Participant participant() {

		Participant participant = Participant.builder()
				.name("Acme Corp")
				.email("ops@acme.example")
				.authType(AuthType.EXTENDED)
				.participantType(ParticipantType.CORPORATE)
				.active(true)
				.twoFactorAuthEnabled(true)
				.rtgsStpEnabled(false)
				.build();
		participant.setId(CLIENT_ID);
		return participant;
	}

	private User user() {

		User user = User.builder()
				.firstName("John")
				.lastName("Smith")
				.email("john@acme.example")
				.msisdn("263771234567")
				.active(true)
				.credential(Credential.builder().username("jsmith").build())
				.build();
		user.setId(USER_ID);
		return user;
	}

	private static StatusUpdateDto status(Status value) {

		StatusUpdateDto dto = new StatusUpdateDto();
		dto.setStatus(value);
		return dto;
	}

	@Nested
	@DisplayName("UPDATE_CLIENT_DETAILS")
	class UpdateClientDetails {

		private ClientMaintenanceChangeHandlers.UpdateClientDetails handler;

		@BeforeEach
		void setUp() {

			handler = new ClientMaintenanceChangeHandlers.UpdateClientDetails(objectMapper, participantService);
		}

		private UpdateClientDetailsDto payload() {

			UpdateClientDetailsDto dto = new UpdateClientDetailsDto();
			dto.setName("Acme Holdings");
			dto.setEmail("finance@acme.example");
			dto.setAuthType(AuthType.TIERED);
			dto.setTwoFactorAuthEnabled(true);
			dto.setRtgsStpEnabled(true);
			return dto;
		}

		@Test
		void answersForItsOwnOperation() {

			assertThat(handler.operation()).isEqualTo(BackOfficeOperation.UPDATE_CLIENT_DETAILS);
		}

		@Test
		void appliesThroughTheSameServiceTheScreenUsed() throws Exception {

			String affected = handler.execute(
					request(BackOfficeOperation.UPDATE_CLIENT_DETAILS, CLIENT_ID, CLIENT_ID, payload()));

			assertThat(affected).isEqualTo(CLIENT_ID);

			ArgumentCaptor<UpdateClientDetailsDto> applied =
					ArgumentCaptor.forClass(UpdateClientDetailsDto.class);
			verify(participantService).updateClientDetails(eq(CLIENT_ID), applied.capture());
			assertThat(applied.getValue().getName()).isEqualTo("Acme Holdings");
			assertThat(applied.getValue().getAuthType()).isEqualTo(AuthType.TIERED);
		}

		/**
		 * Only the five fields a details save can change. A snapshot over the whole record would refuse
		 * a request because an unrelated column moved — a diff nobody can act on, and a queue that
		 * empties itself into failures.
		 */
		@Test
		void snapshotCarriesOnlyTheFieldsThisSaveCanChangeInAFixedOrder() throws Exception {

			when(participantService.findByIdAndValidate(CLIENT_ID)).thenReturn(participant());

			assertThat(handler.snapshot(
					request(BackOfficeOperation.UPDATE_CLIENT_DETAILS, CLIENT_ID, CLIENT_ID, payload())))
					.isEqualTo("{\"name\":\"Acme Corp\",\"email\":\"ops@acme.example\","
							+ "\"authType\":\"EXTENDED\",\"twoFactorAuthEnabled\":true,"
							+ "\"rtgsStpEnabled\":false}");
		}

		@Test
		void theSameRecordAlwaysSnapshotsToTheSameString() throws Exception {

			when(participantService.findByIdAndValidate(CLIENT_ID)).thenReturn(participant());

			BackOfficeChangeRequest request =
					request(BackOfficeOperation.UPDATE_CLIENT_DETAILS, CLIENT_ID, CLIENT_ID, payload());

			assertThat(handler.snapshot(request)).isEqualTo(handler.snapshot(request));
		}

		@Test
		void refusesARequestThatNamesNoClient() throws Exception {

			BackOfficeChangeRequest request =
					request(BackOfficeOperation.UPDATE_CLIENT_DETAILS, null, null, payload());

			assertThatThrownBy(() -> handler.execute(request)).isInstanceOf(ValidationException.class);

			verify(participantService, never()).updateClientDetails(anyString(), any());
		}
	}

	@Nested
	@DisplayName("CHANGE_CLIENT_STATUS")
	class ChangeClientStatus {

		private ClientMaintenanceChangeHandlers.ChangeClientStatus handler;

		@BeforeEach
		void setUp() {

			handler = new ClientMaintenanceChangeHandlers.ChangeClientStatus(objectMapper, participantService);
		}

		@Test
		void answersForItsOwnOperation() {

			assertThat(handler.operation()).isEqualTo(BackOfficeOperation.CHANGE_CLIENT_STATUS);
		}

		// ACTIVE is the only value that means "on" — anything else deactivates, so the boolean must be
		// derived from the payload's own vocabulary rather than from the operation.
		@Test
		void activeStatusReactivatesTheClient() throws Exception {

			String affected = handler.execute(request(BackOfficeOperation.CHANGE_CLIENT_STATUS, CLIENT_ID,
					CLIENT_ID, status(Status.ACTIVE)));

			assertThat(affected).isEqualTo(CLIENT_ID);
			verify(participantService).changeActiveStatus(CLIENT_ID, true);
		}

		@Test
		void anyOtherStatusDeactivatesTheClient() throws Exception {

			handler.execute(request(BackOfficeOperation.CHANGE_CLIENT_STATUS, CLIENT_ID, CLIENT_ID,
					status(Status.INACTIVE)));

			verify(participantService).changeActiveStatus(CLIENT_ID, false);
		}

		/**
		 * Keyed "status" with the payload's own ACTIVE/INACTIVE vocabulary, not a boolean "active": the
		 * checker's comparison lines before and after up BY FIELD NAME, so a snapshot naming the same
		 * fact differently renders two half-empty rows instead of one that shows the change.
		 */
		@Test
		void snapshotSpeaksThePayloadsOwnVocabulary() throws Exception {

			when(participantService.findByIdAndValidate(CLIENT_ID)).thenReturn(participant());

			assertThat(handler.snapshot(request(BackOfficeOperation.CHANGE_CLIENT_STATUS, CLIENT_ID,
					CLIENT_ID, status(Status.INACTIVE))))
					.isEqualTo("{\"status\":\"ACTIVE\"}");
		}
	}

	@Nested
	@DisplayName("UPDATE_USER_DETAILS")
	class UpdateUserDetails {

		private ClientMaintenanceChangeHandlers.UpdateUserDetails handler;

		@BeforeEach
		void setUp() {

			handler = new ClientMaintenanceChangeHandlers.UpdateUserDetails(objectMapper, userService);
		}

		private UpdateUserDetailsDto payload() {

			UpdateUserDetailsDto dto = new UpdateUserDetailsDto();
			dto.setFirstName("Jane");
			dto.setLastName("Doe");
			dto.setEmail("jane@acme.example");
			dto.setMsisdn("263779999999");
			dto.setUsername("jdoe");
			return dto;
		}

		@Test
		void answersForItsOwnOperation() {

			assertThat(handler.operation()).isEqualTo(BackOfficeOperation.UPDATE_USER_DETAILS);
		}

		// Scoped by BOTH ids: the client the maker was authorised on, and the user the request targets.
		@Test
		void appliesThroughTheSameServiceTheScreenUsed() throws Exception {

			String affected = handler.execute(
					request(BackOfficeOperation.UPDATE_USER_DETAILS, CLIENT_ID, USER_ID, payload()));

			assertThat(affected).isEqualTo(USER_ID);

			ArgumentCaptor<UpdateUserDetailsDto> applied = ArgumentCaptor.forClass(UpdateUserDetailsDto.class);
			verify(userService).updateUserDetails(eq(CLIENT_ID), eq(USER_ID), applied.capture());
			assertThat(applied.getValue().getUsername()).isEqualTo("jdoe");
		}

		@Test
		void snapshotCarriesTheContactFieldsInAFixedOrder() throws Exception {

			when(userService.getClientUser(CLIENT_ID, USER_ID)).thenReturn(Optional.of(user()));

			assertThat(handler.snapshot(
					request(BackOfficeOperation.UPDATE_USER_DETAILS, CLIENT_ID, USER_ID, payload())))
					.isEqualTo("{\"firstName\":\"John\",\"lastName\":\"Smith\","
							+ "\"email\":\"john@acme.example\",\"msisdn\":\"263771234567\","
							+ "\"username\":\"jsmith\"}");
		}

		/**
		 * A user who has since been moved off this client must refuse rather than snapshot nothing —
		 * a reused id must never end up editing somebody else.
		 */
		@Test
		void refusesAUserThatNoLongerBelongsToTheClient() throws Exception {

			when(userService.getClientUser(CLIENT_ID, USER_ID)).thenReturn(Optional.empty());

			BackOfficeChangeRequest request =
					request(BackOfficeOperation.UPDATE_USER_DETAILS, CLIENT_ID, USER_ID, payload());

			assertThatThrownBy(() -> handler.snapshot(request))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("no longer belongs");
		}

		@Test
		void refusesARequestThatNamesNoUser() throws Exception {

			BackOfficeChangeRequest request =
					request(BackOfficeOperation.UPDATE_USER_DETAILS, CLIENT_ID, null, payload());

			assertThatThrownBy(() -> handler.execute(request)).isInstanceOf(ValidationException.class);

			verify(userService, never()).updateUserDetails(anyString(), anyString(), any());
		}
	}

	@Nested
	@DisplayName("UPDATE_USER_PERMISSIONS")
	class UpdateUserPermissions {

		private ClientMaintenanceChangeHandlers.UpdateUserPermissions handler;

		@BeforeEach
		void setUp() {

			handler = new ClientMaintenanceChangeHandlers.UpdateUserPermissions(objectMapper, userService);
		}

		private UpdateUserPermissionsDto payload() {

			UpdateUserPermissionsDto dto = new UpdateUserPermissionsDto();
			dto.setPermissions(List.of("ROLE_CLIENT_ACCOUNT_BALANCE"));
			return dto;
		}

		@Test
		void answersForItsOwnOperation() {

			assertThat(handler.operation()).isEqualTo(BackOfficeOperation.UPDATE_USER_PERMISSIONS);
		}

		@Test
		void appliesThroughTheSameServiceTheScreenUsed() throws Exception {

			String affected = handler.execute(
					request(BackOfficeOperation.UPDATE_USER_PERMISSIONS, CLIENT_ID, USER_ID, payload()));

			assertThat(affected).isEqualTo(USER_ID);

			ArgumentCaptor<UpdateUserPermissionsDto> applied =
					ArgumentCaptor.forClass(UpdateUserPermissionsDto.class);
			verify(userService).updateUserPermissions(eq(CLIENT_ID), eq(USER_ID), applied.capture());
			assertThat(applied.getValue().getPermissions()).containsExactly("ROLE_CLIENT_ACCOUNT_BALANCE");
		}

		/**
		 * SORTED, not in whatever order the persisted set iterated in — an unordered mandate would look
		 * like a concurrent change and refuse a request nobody had touched.
		 */
		@Test
		void snapshotSortsTheMandateSoAnUnchangedOneAlwaysMatches() throws Exception {

			User user = user();
			user.setPermissions(new LinkedHashSet<>(List.of(
					Permission.builder().name(SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION).build(),
					Permission.builder().name(SystemPermission.ROLE_CLIENT_ACCOUNT_BALANCE).build())));

			when(userService.getClientUser(CLIENT_ID, USER_ID)).thenReturn(Optional.of(user));

			assertThat(handler.snapshot(
					request(BackOfficeOperation.UPDATE_USER_PERMISSIONS, CLIENT_ID, USER_ID, payload())))
					.isEqualTo("{\"permissions\":[\"ROLE_CLIENT_ACCOUNT_BALANCE\",\"ROLE_CLIENT_INITIATE_TRANSACTION\"]}");
		}

		@Test
		void aUserWithNoMandateSnapshotsAnEmptyListRatherThanFailing() throws Exception {

			User user = user();
			user.setPermissions(null);

			when(userService.getClientUser(CLIENT_ID, USER_ID)).thenReturn(Optional.of(user));

			assertThat(handler.snapshot(
					request(BackOfficeOperation.UPDATE_USER_PERMISSIONS, CLIENT_ID, USER_ID, payload())))
					.isEqualTo("{\"permissions\":[]}");
		}
	}

	@Nested
	@DisplayName("CHANGE_USER_STATUS")
	class ChangeUserStatus {

		private ClientMaintenanceChangeHandlers.ChangeUserStatus handler;

		@BeforeEach
		void setUp() {

			handler = new ClientMaintenanceChangeHandlers.ChangeUserStatus(objectMapper, userService);
		}

		@Test
		void answersForItsOwnOperation() {

			assertThat(handler.operation()).isEqualTo(BackOfficeOperation.CHANGE_USER_STATUS);
		}

		/**
		 * The id the request TARGETS wins over the id in the body. The capture endpoint checked the
		 * former against the client in the URL; the body is only what the maker typed, and a payload
		 * that named somebody else would otherwise deactivate them under this request's approval.
		 */
		@Test
		void forcesTheTargetIdOverWhateverTheBodySays() throws Exception {

			StatusUpdateDto payload = status(Status.INACTIVE);
			payload.setId("some-other-user");

			String affected = handler.execute(
					request(BackOfficeOperation.CHANGE_USER_STATUS, CLIENT_ID, USER_ID, payload));

			assertThat(affected).isEqualTo(USER_ID);

			ArgumentCaptor<StatusUpdateDto> applied = ArgumentCaptor.forClass(StatusUpdateDto.class);
			verify(userService).updateUserStatus(eq(CLIENT_ID), applied.capture());
			assertThat(applied.getValue().getId()).isEqualTo(USER_ID);
			assertThat(applied.getValue().getStatus()).isEqualTo(Status.INACTIVE);
		}

		@Test
		void snapshotUsesTheSameFieldNameAndVocabularyAsThePayload() throws Exception {

			when(userService.getClientUser(CLIENT_ID, USER_ID)).thenReturn(Optional.of(user()));

			assertThat(handler.snapshot(request(BackOfficeOperation.CHANGE_USER_STATUS, CLIENT_ID, USER_ID,
					status(Status.INACTIVE))))
					.isEqualTo("{\"status\":\"ACTIVE\"}");
		}
	}

	@Nested
	@DisplayName("DELETE_CORPORATE_USER")
	class DeleteCorporateUser {

		private ClientMaintenanceChangeHandlers.DeleteCorporateUser handler;

		@BeforeEach
		void setUp() {

			handler = new ClientMaintenanceChangeHandlers.DeleteCorporateUser(objectMapper, userService);
		}

		@Test
		void answersForItsOwnOperation() {

			assertThat(handler.operation()).isEqualTo(BackOfficeOperation.DELETE_CORPORATE_USER);
		}

		@Test
		void deletesThroughTheSameServiceTheScreenUsed() throws Exception {

			String affected = handler.execute(
					request(BackOfficeOperation.DELETE_CORPORATE_USER, CLIENT_ID, USER_ID, null));

			assertThat(affected).isEqualTo(USER_ID);
			verify(userService).deleteUser(CLIENT_ID, USER_ID);
		}

		/**
		 * A deletion carries no payload, so the snapshot is the ONLY thing proving the person being
		 * removed is still the person the maker looked at — a reused id must never delete somebody else.
		 */
		@Test
		void snapshotIdentifiesThePersonBeingDeleted() throws Exception {

			when(userService.getClientUser(CLIENT_ID, USER_ID)).thenReturn(Optional.of(user()));

			assertThat(handler.snapshot(
					request(BackOfficeOperation.DELETE_CORPORATE_USER, CLIENT_ID, USER_ID, null)))
					.isEqualTo("{\"email\":\"john@acme.example\",\"active\":true}");
		}
	}

	@Nested
	@DisplayName("UNLINK_CLIENT_ACCOUNT")
	class UnlinkClientAccount {

		private ClientMaintenanceChangeHandlers.UnlinkClientAccount handler;

		@BeforeEach
		void setUp() {

			handler = new ClientMaintenanceChangeHandlers.UnlinkClientAccount(objectMapper, clientAccountService);
		}

		@Test
		void answersForItsOwnOperation() {

			assertThat(handler.operation()).isEqualTo(BackOfficeOperation.UNLINK_CLIENT_ACCOUNT);
		}

		@Test
		void unlinksThroughTheSameServiceTheScreenUsed() throws Exception {

			String affected = handler.execute(
					request(BackOfficeOperation.UNLINK_CLIENT_ACCOUNT, CLIENT_ID, "account-9", null));

			assertThat(affected).isEqualTo("account-9");
			verify(clientAccountService).unlinkAccount(CLIENT_ID, "account-9");
		}

		@Test
		void snapshotNamesTheAccountBeingUnlinked() throws Exception {

			when(clientAccountService.getClientAccount(CLIENT_ID, "account-9"))
					.thenReturn(Optional.of(ClientAccount.builder().accountNumber("1234567890").build()));

			assertThat(handler.snapshot(
					request(BackOfficeOperation.UNLINK_CLIENT_ACCOUNT, CLIENT_ID, "account-9", null)))
					.isEqualTo("{\"accountNumber\":\"1234567890\"}");
		}

		// An account somebody else has already unlinked has nothing to snapshot, and approving the
		// request would unlink whatever now sits behind that id.
		@Test
		void refusesAnAccountThatIsNoLongerLinked() throws Exception {

			when(clientAccountService.getClientAccount(CLIENT_ID, "account-9")).thenReturn(Optional.empty());

			BackOfficeChangeRequest request =
					request(BackOfficeOperation.UNLINK_CLIENT_ACCOUNT, CLIENT_ID, "account-9", null);

			assertThatThrownBy(() -> handler.snapshot(request))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("no longer linked");
		}
	}

	@Nested
	@DisplayName("CONVERT_TO_INDIVIDUAL")
	class ConvertToIndividual {

		private ClientMaintenanceChangeHandlers.ConvertToIndividual handler;

		@BeforeEach
		void setUp() {

			handler = new ClientMaintenanceChangeHandlers.ConvertToIndividual(
					objectMapper, conversionService, participantService);
		}

		@Test
		void answersForItsOwnOperation() {

			assertThat(handler.operation()).isEqualTo(BackOfficeOperation.CONVERT_TO_INDIVIDUAL);
		}

		@Test
		void convertsThroughTheSameServiceTheScreenUsed() throws Exception {

			String affected = handler.execute(
					request(BackOfficeOperation.CONVERT_TO_INDIVIDUAL, CLIENT_ID, CLIENT_ID, null));

			assertThat(affected).isEqualTo(CLIENT_ID);
			verify(conversionService).convertToIndividual(CLIENT_ID);
		}

		// The type is what the conversion changes, so it is what a second conversion in the meantime
		// would have moved — the snapshot has to carry it.
		@Test
		void snapshotCarriesTheTypeAndNameInAFixedOrder() throws Exception {

			when(participantService.findByIdAndValidate(CLIENT_ID)).thenReturn(participant());

			assertThat(handler.snapshot(
					request(BackOfficeOperation.CONVERT_TO_INDIVIDUAL, CLIENT_ID, CLIENT_ID, null)))
					.isEqualTo("{\"participantType\":\"CORPORATE\",\"name\":\"Acme Corp\"}");
		}
	}

	@Nested
	@DisplayName("DELETE_INDIVIDUAL_PROFILE")
	class DeleteIndividualProfile {

		private ClientMaintenanceChangeHandlers.DeleteIndividualProfile handler;

		@BeforeEach
		void setUp() {

			handler = new ClientMaintenanceChangeHandlers.DeleteIndividualProfile(
					objectMapper, individualProfileService, participantService);
		}

		@Test
		void answersForItsOwnOperation() {

			assertThat(handler.operation()).isEqualTo(BackOfficeOperation.DELETE_INDIVIDUAL_PROFILE);
		}

		@Test
		void deletesThroughTheSameServiceTheScreenUsed() throws Exception {

			String affected = handler.execute(
					request(BackOfficeOperation.DELETE_INDIVIDUAL_PROFILE, CLIENT_ID, CLIENT_ID, null));

			assertThat(affected).isEqualTo(CLIENT_ID);
			verify(individualProfileService).deleteProfile(CLIENT_ID);
		}

		@Test
		void snapshotIdentifiesTheProfileBeingDeleted() throws Exception {

			when(participantService.findByIdAndValidate(CLIENT_ID)).thenReturn(participant());

			assertThat(handler.snapshot(
					request(BackOfficeOperation.DELETE_INDIVIDUAL_PROFILE, CLIENT_ID, CLIENT_ID, null)))
					.isEqualTo("{\"name\":\"Acme Corp\",\"email\":\"ops@acme.example\"}");
		}

		@Test
		void refusesARequestThatNamesNoClient() throws Exception {

			BackOfficeChangeRequest request =
					request(BackOfficeOperation.DELETE_INDIVIDUAL_PROFILE, null, null, null);

			assertThatThrownBy(() -> handler.execute(request)).isInstanceOf(ValidationException.class);

			verify(individualProfileService, never()).deleteProfile(anyString());
		}
	}

	@Nested
	@DisplayName("no handler applies anything at capture time")
	class NothingAppliesEarly {

		/**
		 * The snapshot runs at capture, on the maker's own request, and again at approval. It must stay
		 * a pure READ: a snapshot with a side effect would apply half the change the moment somebody
		 * captured it, before any checker had seen it.
		 */
		@Test
		void snapshottingReadsAndNeverWrites() throws Exception {

			when(participantService.findByIdAndValidate(CLIENT_ID)).thenReturn(participant());
			when(userService.getClientUser(CLIENT_ID, USER_ID)).thenReturn(Optional.of(user()));

			new ClientMaintenanceChangeHandlers.UpdateClientDetails(objectMapper, participantService)
					.snapshot(request(BackOfficeOperation.UPDATE_CLIENT_DETAILS, CLIENT_ID, CLIENT_ID, null));
			new ClientMaintenanceChangeHandlers.ChangeClientStatus(objectMapper, participantService)
					.snapshot(request(BackOfficeOperation.CHANGE_CLIENT_STATUS, CLIENT_ID, CLIENT_ID, null));
			new ClientMaintenanceChangeHandlers.ChangeUserStatus(objectMapper, userService)
					.snapshot(request(BackOfficeOperation.CHANGE_USER_STATUS, CLIENT_ID, USER_ID, null));

			verify(participantService, never()).updateClientDetails(anyString(), any());
			verify(participantService, never()).changeActiveStatus(anyString(), anyBoolean());
			verify(userService, never()).updateUserStatus(anyString(), any());
		}
	}
}
