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
import zw.co.innbucks.online.banking.domain.dto.ProfileAccessChangeDto;
import zw.co.innbucks.online.banking.domain.dto.ProfileAccessDto;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeChangeRequestStatus;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;
import zw.co.innbucks.online.banking.service.UserProfileAccessService;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The four profile-access handlers. A link is what lets somebody act — and move money — at a company
 * they do not belong to, so each of these is the moment a second officer's decision actually takes
 * effect, and (while the kill switch ships FALSE) the moment the maker's own call does.
 *
 * <p>Each handler reaches the SAME {@code UserProfileAccessService} method the screen called before
 * the gate existed, and takes the link id from the request's target while the user comes out of the
 * payload. Both halves matter: the service looks a link up through its owner, so a handler that
 * passed the wrong one either finds nothing or, worse, finds somebody else's link of the same id.
 */
@ExtendWith(MockitoExtension.class)
class ProfileAccessChangeHandlersTest {

	private static final String CLIENT_ID      = "client-1";
	private static final String USER_ID        = "user-1";
	private static final String LINK_ID        = "link-1";
	private static final String PARTICIPANT_ID = "profile-9";

	@Mock private UserProfileAccessService profileAccessService;

	private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

	private BackOfficeChangeRequest request(BackOfficeOperation operation, String targetId,
	                                        ProfileAccessChangeDto payload) throws Exception {

		return BackOfficeChangeRequest.builder()
				.operation(operation)
				.status(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION)
				.clientId(CLIENT_ID)
				.targetId(targetId)
				.createdBy("maker-1")
				.payload(payload == null ? null : objectMapper.writeValueAsString(payload))
				.build();
	}

	private static ProfileAccessDto link(boolean active, List<String> permissions) {

		return ProfileAccessDto.builder()
				.linkId(LINK_ID)
				.participantId(PARTICIPANT_ID)
				.active(active)
				.permissions(permissions)
				.build();
	}

	@Nested
	@DisplayName("GRANT_PROFILE_ACCESS")
	class Grant {

		private ProfileAccessChangeHandlers.GrantProfileAccess handler;

		@BeforeEach
		void setUp() {

			handler = new ProfileAccessChangeHandlers.GrantProfileAccess(objectMapper, profileAccessService);
		}

		private ProfileAccessChangeDto payload(List<String> permissions) {

			return ProfileAccessChangeDto.builder()
					.userId(USER_ID)
					.participantId(PARTICIPANT_ID)
					.permissions(permissions)
					.build();
		}

		@Test
		void answersForItsOwnOperation() {

			assertThat(handler.operation()).isEqualTo(BackOfficeOperation.GRANT_PROFILE_ACCESS);
		}

		@Test
		void grantsThroughTheSameServiceTheScreenUsed() throws Exception {

			when(profileAccessService.grantAccess(eq(USER_ID), eq(PARTICIPANT_ID), any()))
					.thenReturn(link(true, List.of("ROLE_CLIENT_ACCOUNT_BALANCE")));

			String linkId = handler.execute(request(BackOfficeOperation.GRANT_PROFILE_ACCESS, null,
					payload(List.of("ROLE_CLIENT_ACCOUNT_BALANCE"))));

			assertThat(linkId).isEqualTo(LINK_ID);

			@SuppressWarnings("unchecked")
			ArgumentCaptor<Set<String>> mandate = ArgumentCaptor.forClass(Set.class);
			verify(profileAccessService).grantAccess(eq(USER_ID), eq(PARTICIPANT_ID), mandate.capture());
			assertThat(mandate.getValue()).containsExactly("ROLE_CLIENT_ACCOUNT_BALANCE");
		}

		/**
		 * An empty mandate is legitimate — it grants sign-in and nothing else — so a missing list must
		 * read as empty rather than refuse the request or, worse, arrive as a null the service walks off.
		 */
		@Test
		void aMissingMandateGrantsSignInAndNothingElse() throws Exception {

			when(profileAccessService.grantAccess(eq(USER_ID), eq(PARTICIPANT_ID), any()))
					.thenReturn(link(true, List.of()));

			handler.execute(request(BackOfficeOperation.GRANT_PROFILE_ACCESS, null, payload(null)));

			@SuppressWarnings("unchecked")
			ArgumentCaptor<Set<String>> mandate = ArgumentCaptor.forClass(Set.class);
			verify(profileAccessService).grantAccess(eq(USER_ID), eq(PARTICIPANT_ID), mandate.capture());
			assertThat(mandate.getValue()).isEmpty();
		}

		/**
		 * A profile the user can already reach is refused at capture. The grant refuses it too, but only
		 * after a checker has spent an approval on it — and a grant carries no target id, so nothing
		 * stops the same profile being captured twice over in the meantime.
		 */
		@Test
		void validateRefusesAProfileTheUserCanAlreadyReach() throws Exception {

			when(profileAccessService.getProfileAccess(USER_ID)).thenReturn(List.of(link(true, List.of())));

			assertThatThrownBy(() -> handler.validate(request(BackOfficeOperation.GRANT_PROFILE_ACCESS,
					null, payload(List.of()))))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("already linked");
		}

		/** Every link counts, SUSPENDED ones included — a suspended link is restored, never duplicated. */
		@Test
		void aSuspendedLinkStillCountsAsAlreadyLinked() throws Exception {

			when(profileAccessService.getProfileAccess(USER_ID)).thenReturn(List.of(link(false, List.of())));

			assertThatThrownBy(() -> handler.validate(request(BackOfficeOperation.GRANT_PROFILE_ACCESS,
					null, payload(List.of()))))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("restore the existing link");
		}

		@Test
		void validateRefusesAGrantThatNamesNoProfile() throws Exception {

			BackOfficeChangeRequest request = request(BackOfficeOperation.GRANT_PROFILE_ACCESS, null,
					ProfileAccessChangeDto.builder().userId(USER_ID).build());

			assertThatThrownBy(() -> handler.validate(request))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("profile is required");

			verify(profileAccessService, never()).getProfileAccess(anyString());
		}

		@Test
		void validateRefusesAGrantThatNamesNobody() throws Exception {

			BackOfficeChangeRequest request = request(BackOfficeOperation.GRANT_PROFILE_ACCESS, null,
					ProfileAccessChangeDto.builder().participantId(PARTICIPANT_ID).build());

			assertThatThrownBy(() -> handler.validate(request))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("whose profile access");
		}

		@Test
		void validateAcceptsAProfileTheUserCannotYetReach() throws Exception {

			when(profileAccessService.getProfileAccess(USER_ID))
					.thenReturn(List.of(ProfileAccessDto.builder()
							.linkId("link-other").participantId("some-other-profile").active(true).build()));

			BackOfficeChangeRequest request =
					request(BackOfficeOperation.GRANT_PROFILE_ACCESS, null, payload(List.of()));

			assertThatCode(() -> handler.validate(request)).doesNotThrowAnyException();
		}

		// Nothing exists yet, so there is nothing to have changed underneath the request.
		@Test
		void hasNoSnapshot() throws Exception {

			assertThat(handler.snapshot(
					request(BackOfficeOperation.GRANT_PROFILE_ACCESS, null, payload(List.of())))).isNull();
		}
	}

	@Nested
	@DisplayName("UPDATE_PROFILE_ACCESS_PERMISSIONS")
	class UpdatePermissions {

		private ProfileAccessChangeHandlers.UpdateProfileAccessPermissions handler;

		@BeforeEach
		void setUp() {

			handler = new ProfileAccessChangeHandlers.UpdateProfileAccessPermissions(
					objectMapper, profileAccessService);
		}

		private ProfileAccessChangeDto payload(List<String> permissions) {

			return ProfileAccessChangeDto.builder()
					.userId(USER_ID)
					.linkId(LINK_ID)
					.permissions(permissions)
					.build();
		}

		@Test
		void answersForItsOwnOperation() {

			assertThat(handler.operation())
					.isEqualTo(BackOfficeOperation.UPDATE_PROFILE_ACCESS_PERMISSIONS);
		}

		/** The link comes off the request's TARGET, the user out of the payload — the service needs both. */
		@Test
		void reMandatesTheLinkThroughTheSameServiceTheScreenUsed() throws Exception {

			when(profileAccessService.updateAccess(eq(USER_ID), eq(LINK_ID), any()))
					.thenReturn(link(true, List.of("ROLE_CLIENT_ACCOUNT_BALANCE")));

			String linkId = handler.execute(request(BackOfficeOperation.UPDATE_PROFILE_ACCESS_PERMISSIONS,
					LINK_ID, payload(List.of("ROLE_CLIENT_ACCOUNT_BALANCE"))));

			assertThat(linkId).isEqualTo(LINK_ID);

			@SuppressWarnings("unchecked")
			ArgumentCaptor<Set<String>> mandate = ArgumentCaptor.forClass(Set.class);
			verify(profileAccessService).updateAccess(eq(USER_ID), eq(LINK_ID), mandate.capture());
			assertThat(mandate.getValue()).containsExactly("ROLE_CLIENT_ACCOUNT_BALANCE");
		}

		@Test
		void refusesARequestThatNamesNoLink() throws Exception {

			BackOfficeChangeRequest request = request(BackOfficeOperation.UPDATE_PROFILE_ACCESS_PERMISSIONS,
					null, payload(List.of()));

			assertThatThrownBy(() -> handler.execute(request)).isInstanceOf(ValidationException.class);

			verify(profileAccessService, never()).updateAccess(anyString(), anyString(), any());
		}

		/**
		 * SORTED, so an unchanged mandate always serialises identically — an unordered set would read as
		 * a concurrent change and refuse a request nobody had touched.
		 */
		@Test
		void snapshotSortsTheMandate() throws Exception {

			when(profileAccessService.getProfileAccess(USER_ID)).thenReturn(List.of(
					link(true, List.of("ROLE_CLIENT_INITIATE_TRANSACTION", "ROLE_CLIENT_ACCOUNT_BALANCE"))));

			assertThat(handler.snapshot(request(BackOfficeOperation.UPDATE_PROFILE_ACCESS_PERMISSIONS,
					LINK_ID, payload(List.of()))))
					.isEqualTo("{\"permissions\":[\"ROLE_CLIENT_ACCOUNT_BALANCE\","
							+ "\"ROLE_CLIENT_INITIATE_TRANSACTION\"]}");
		}

		@Test
		void aLinkWithNoMandateSnapshotsAnEmptyListRatherThanFailing() throws Exception {

			when(profileAccessService.getProfileAccess(USER_ID)).thenReturn(List.of(link(true, null)));

			assertThat(handler.snapshot(request(BackOfficeOperation.UPDATE_PROFILE_ACCESS_PERMISSIONS,
					LINK_ID, payload(List.of()))))
					.isEqualTo("{\"permissions\":[]}");
		}

		// A link somebody else revoked in the meantime must refuse, not re-mandate whatever now
		// answers to that id.
		@Test
		void refusesALinkThatNoLongerExists() throws Exception {

			when(profileAccessService.getProfileAccess(USER_ID)).thenReturn(List.of());

			BackOfficeChangeRequest request = request(BackOfficeOperation.UPDATE_PROFILE_ACCESS_PERMISSIONS,
					LINK_ID, payload(List.of()));

			assertThatThrownBy(() -> handler.snapshot(request))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("no longer exists");
		}
	}

	@Nested
	@DisplayName("CHANGE_PROFILE_ACCESS_STATUS")
	class ChangeStatus {

		private ProfileAccessChangeHandlers.ChangeProfileAccessStatus handler;

		@BeforeEach
		void setUp() {

			handler = new ProfileAccessChangeHandlers.ChangeProfileAccessStatus(
					objectMapper, profileAccessService);
		}

		private ProfileAccessChangeDto payload(Boolean active) {

			return ProfileAccessChangeDto.builder().userId(USER_ID).linkId(LINK_ID).active(active).build();
		}

		@Test
		void answersForItsOwnOperation() {

			assertThat(handler.operation()).isEqualTo(BackOfficeOperation.CHANGE_PROFILE_ACCESS_STATUS);
		}

		@Test
		void suspendsThroughTheSameServiceTheScreenUsed() throws Exception {

			when(profileAccessService.setAccessActive(USER_ID, LINK_ID, false))
					.thenReturn(link(false, List.of()));

			String linkId = handler.execute(
					request(BackOfficeOperation.CHANGE_PROFILE_ACCESS_STATUS, LINK_ID, payload(false)));

			assertThat(linkId).isEqualTo(LINK_ID);
			verify(profileAccessService).setAccessActive(USER_ID, LINK_ID, false);
		}

		@Test
		void restoresThroughTheSameServiceTheScreenUsed() throws Exception {

			when(profileAccessService.setAccessActive(USER_ID, LINK_ID, true))
					.thenReturn(link(true, List.of()));

			handler.execute(request(BackOfficeOperation.CHANGE_PROFILE_ACCESS_STATUS, LINK_ID, payload(true)));

			verify(profileAccessService).setAccessActive(USER_ID, LINK_ID, true);
		}

		/**
		 * A null flag must SUSPEND, not restore. The safe reading of "we do not know what was asked for"
		 * is the one that withdraws access rather than the one that hands it back.
		 */
		@Test
		void aMissingFlagSuspendsRatherThanRestores() throws Exception {

			when(profileAccessService.setAccessActive(USER_ID, LINK_ID, false))
					.thenReturn(link(false, List.of()));

			handler.execute(request(BackOfficeOperation.CHANGE_PROFILE_ACCESS_STATUS, LINK_ID, payload(null)));

			verify(profileAccessService).setAccessActive(USER_ID, LINK_ID, false);
		}

		@Test
		void snapshotCarriesWhetherTheLinkIsLiveToday() throws Exception {

			when(profileAccessService.getProfileAccess(USER_ID)).thenReturn(List.of(link(true, List.of())));

			assertThat(handler.snapshot(
					request(BackOfficeOperation.CHANGE_PROFILE_ACCESS_STATUS, LINK_ID, payload(false))))
					.isEqualTo("{\"active\":true}");
		}
	}

	@Nested
	@DisplayName("REVOKE_PROFILE_ACCESS")
	class Revoke {

		private ProfileAccessChangeHandlers.RevokeProfileAccess handler;

		@BeforeEach
		void setUp() {

			handler = new ProfileAccessChangeHandlers.RevokeProfileAccess(objectMapper, profileAccessService);
		}

		private ProfileAccessChangeDto payload() {

			return ProfileAccessChangeDto.builder().userId(USER_ID).linkId(LINK_ID).build();
		}

		@Test
		void answersForItsOwnOperation() {

			assertThat(handler.operation()).isEqualTo(BackOfficeOperation.REVOKE_PROFILE_ACCESS);
		}

		@Test
		void revokesThroughTheSameServiceTheScreenUsed() throws Exception {

			String linkId = handler.execute(
					request(BackOfficeOperation.REVOKE_PROFILE_ACCESS, LINK_ID, payload()));

			assertThat(linkId).isEqualTo(LINK_ID);
			verify(profileAccessService).revokeAccess(USER_ID, LINK_ID);
		}

		/**
		 * A revoke carries no values of its own, so the snapshot is what proves the link being removed
		 * is still the link the maker looked at. Fixed key order, because the staleness check compares
		 * the two documents as strings.
		 */
		@Test
		void snapshotIdentifiesTheLinkBeingRemovedInAFixedOrder() throws Exception {

			when(profileAccessService.getProfileAccess(USER_ID)).thenReturn(List.of(link(true, List.of())));

			assertThat(handler.snapshot(request(BackOfficeOperation.REVOKE_PROFILE_ACCESS, LINK_ID, payload())))
					.isEqualTo("{\"participantId\":\"profile-9\",\"active\":true}");
		}

		@Test
		void theSameLinkAlwaysSnapshotsToTheSameString() throws Exception {

			when(profileAccessService.getProfileAccess(USER_ID)).thenReturn(List.of(link(true, List.of())));

			BackOfficeChangeRequest request =
					request(BackOfficeOperation.REVOKE_PROFILE_ACCESS, LINK_ID, payload());

			assertThat(handler.snapshot(request)).isEqualTo(handler.snapshot(request));
		}

		@Test
		void refusesARequestThatNamesNoLink() throws Exception {

			BackOfficeChangeRequest request =
					request(BackOfficeOperation.REVOKE_PROFILE_ACCESS, null, payload());

			assertThatThrownBy(() -> handler.execute(request)).isInstanceOf(ValidationException.class);

			verify(profileAccessService, never()).revokeAccess(anyString(), anyString());
		}
	}

	@Nested
	@DisplayName("no handler applies anything while it is only snapshotting")
	class NothingAppliesEarly {

		/**
		 * Snapshots run at capture, on the maker's own request, as well as at approval. A snapshot with
		 * a side effect would withdraw or re-mandate access the moment somebody captured the request,
		 * before any checker had seen it.
		 */
		@Test
		void snapshottingReadsAndNeverWrites() throws Exception {

			when(profileAccessService.getProfileAccess(USER_ID)).thenReturn(List.of(link(true, List.of())));

			ProfileAccessChangeDto payload =
					ProfileAccessChangeDto.builder().userId(USER_ID).linkId(LINK_ID).build();

			new ProfileAccessChangeHandlers.UpdateProfileAccessPermissions(objectMapper, profileAccessService)
					.snapshot(request(BackOfficeOperation.UPDATE_PROFILE_ACCESS_PERMISSIONS, LINK_ID, payload));
			new ProfileAccessChangeHandlers.ChangeProfileAccessStatus(objectMapper, profileAccessService)
					.snapshot(request(BackOfficeOperation.CHANGE_PROFILE_ACCESS_STATUS, LINK_ID, payload));
			new ProfileAccessChangeHandlers.RevokeProfileAccess(objectMapper, profileAccessService)
					.snapshot(request(BackOfficeOperation.REVOKE_PROFILE_ACCESS, LINK_ID, payload));

			verify(profileAccessService, never()).updateAccess(anyString(), anyString(), any());
			verify(profileAccessService, never()).setAccessActive(anyString(), anyString(), anyBoolean());
			verify(profileAccessService, never()).revokeAccess(anyString(), anyString());
		}
	}
}
