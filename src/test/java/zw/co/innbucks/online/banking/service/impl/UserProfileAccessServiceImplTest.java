package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.dto.ProfileAccessDto;
import zw.co.innbucks.online.banking.domain.dto.DuplicateUserDto;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.domain.model.UserProfileAccess;
import zw.co.innbucks.online.banking.repository.QueuedActionRepository;
import zw.co.innbucks.online.banking.repository.UserProfileAccessRepository;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.repository.UserRepository;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.PermissionService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserProfileAccessServiceImplTest {

	/**
	 * The user being granted access — deliberately NOT the logged-in operator, so linkedBy is provable.
	 */
	private static final String TARGET_USER_ID = "user-target";
	/** Someone else entirely — the owner of the link a mistyped/stale linkId would otherwise reach. */
	private static final String OTHER_USER_ID  = "someone-else";
	private static final String HOME_ID        = "participant-home";
	private static final String COMPANY_ID     = "participant-profile";
	private static final String LINK_ID        = "link-1";

	@Mock
	private UserProfileAccessRepository linkRepository;
	@Mock
	private UserRepository                userRepository;
	@Mock
	private QueuedActionRepository        queuedActionRepository;
	@Mock
	private ParticipantService            participantService;
	@Mock
	private PermissionService             permissionService;
	@Mock
	private ClientAccountService          clientAccountService;
	@Mock
	private ClientFeatureService          clientFeatureService;
	@Mock
	private AuditEventPublisher           auditEventPublisher;

	private UserProfileAccessServiceImpl service;

	@BeforeEach
	void setUp() {

		MockSecurityContext.setDefaultUser();   // WebUtil.getUserId() → TestFixtures.USER_ID

		service = new UserProfileAccessServiceImpl(linkRepository, userRepository, queuedActionRepository,
				participantService, permissionService, clientAccountService, clientFeatureService,
				auditEventPublisher);

		lenient().when(clientFeatureService.isEnabled(eq(ClientFeature.MULTI_PROFILE_ACCESS), anyString()))
				.thenReturn(true);

		lenient().when(linkRepository.saveAndFlush(any(UserProfileAccess.class))).thenAnswer(i -> {
			UserProfileAccess link = i.getArgument(0);
			if (link.getId() == null) {
				link.setId(LINK_ID);
			}
			return link;
		});
	}

	@AfterEach
	void tearDown() {

		MockSecurityContext.clear();
	}

	// ----- fixtures -----

	private User clientUser() {

		User user = TestFixtures.user();
		user.setId(TARGET_USER_ID);
		user.setParticipantId(HOME_ID);
		return user;
	}

	private Participant participant(String id, String name, ParticipantType type, boolean active) {

		Participant participant = Participant.builder()
				.name(name)
				.participantType(type)
				.active(active)
				.build();
		participant.setId(id);
		return participant;
	}

	private Set<Permission> resolvedPermissions() {

		return TestFixtures.permissionSet(SystemPermission.ROLE_CLIENT,
				SystemPermission.ROLE_CLIENT_ACCOUNT_BALANCE);
	}

	private UserProfileAccess link(String id, String participantId, boolean active) {

		return link(id, TARGET_USER_ID, participantId, active);
	}

	private UserProfileAccess link(String id, String ownerUserId, String participantId, boolean active) {

		UserProfileAccess link = UserProfileAccess.builder()
				.userId(ownerUserId)
				.participantId(participantId)
				.permissions(resolvedPermissions())
				.active(active)
				.linkedBy(TestFixtures.USER_ID)
				.build();
		link.setId(id);
		return link;
	}

	@SuppressWarnings("unchecked")
	private Map<String, Object> capturedSuccessDetails(AuditAction action) {

		ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
		verify(auditEventPublisher).publishSuccess(eq(action), eq("ProfileAccess"), anyString(), captor.capture());
		return captor.getValue();
	}

	@Nested
	@DisplayName("grantAccess()")
	class LinkParticipant {

		private void homeAndTargetExist() {

			lenient().when(userRepository.findById(TARGET_USER_ID)).thenReturn(Optional.of(clientUser()));
			lenient().when(participantService.get(HOME_ID))
					.thenReturn(Optional.of(participant(HOME_ID, "Home Corp", ParticipantType.CORPORATE, true)));
			lenient().when(participantService.get(COMPANY_ID))
					.thenReturn(Optional.of(participant(COMPANY_ID, "Beta Corp", ParticipantType.CORPORATE, true)));
		}

		@Test
		void createsActiveLinkAndAuditsIt() throws Exception {

			homeAndTargetExist();
			when(linkRepository.findFirstByUserIdAndParticipantId(TARGET_USER_ID, COMPANY_ID))
					.thenReturn(Optional.empty());
			Set<Permission> permissions = resolvedPermissions();
			when(permissionService.resolveClientPermissions(Set.of("ACCOUNT_BALANCE"))).thenReturn(permissions);

			ProfileAccessDto dto = service.grantAccess(TARGET_USER_ID, COMPANY_ID, Set.of("ACCOUNT_BALANCE"));

			ArgumentCaptor<UserProfileAccess> saved = ArgumentCaptor.forClass(UserProfileAccess.class);
			verify(linkRepository).saveAndFlush(saved.capture());
			assertThat(saved.getValue().isActive()).isTrue();
			assertThat(saved.getValue().getUserId()).isEqualTo(TARGET_USER_ID);
			assertThat(saved.getValue().getParticipantId()).isEqualTo(COMPANY_ID);
			assertThat(saved.getValue().getPermissions()).isEqualTo(permissions);
			assertThat(saved.getValue().getLinkedBy()).isEqualTo(TestFixtures.USER_ID);

			Map<String, Object> details = capturedSuccessDetails(AuditAction.PROFILE_ACCESS_GRANTED);
			assertThat(details).containsEntry("profileName", "Beta Corp");
			assertThat(details).containsEntry("participantId", COMPANY_ID);
			assertThat(details.get("permissions").toString())
					.contains("ROLE_CLIENT_ACCOUNT_BALANCE");

			assertThat(dto.isHome()).isFalse();
			assertThat(dto.isActive()).isTrue();
			assertThat(dto.getLinkId()).isEqualTo(LINK_ID);
			assertThat(dto.getParticipantName()).isEqualTo("Beta Corp");
			assertThat(dto.getParticipantType()).isEqualTo(ParticipantType.CORPORATE);
			assertThat(dto.getPermissions()).containsExactly("ACCOUNT_BALANCE");
		}

		@Test
		void featureOffIsRefusedAndAudited() {

			// The feature is now resolved on the target user's home type, so the user must exist to reach it.
			homeAndTargetExist();
			when(clientFeatureService.isEnabled(eq(ClientFeature.MULTI_PROFILE_ACCESS), anyString()))
					.thenReturn(false);

			assertThatThrownBy(() -> service.grantAccess(TARGET_USER_ID, COMPANY_ID, Set.of()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("not enabled");

			verify(auditEventPublisher).publishDenied(eq(AuditAction.PROFILE_ACCESS_GRANTED), anyString(), any());
			verify(linkRepository, never()).saveAndFlush(any());
		}

		@Test
		void unknownUserIsRefusedAndAudited() {

			when(userRepository.findById(TARGET_USER_ID)).thenReturn(Optional.empty());

			assertThatThrownBy(() -> service.grantAccess(TARGET_USER_ID, COMPANY_ID, Set.of()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("User not found");

			verify(auditEventPublisher).publishDenied(eq(AuditAction.PROFILE_ACCESS_GRANTED), anyString(), any());
			verify(linkRepository, never()).saveAndFlush(any());
		}

		@Test
		void backOfficeStaffCannotBeLinked() {

			when(userRepository.findById(TARGET_USER_ID)).thenReturn(Optional.of(clientUser()));
			when(participantService.get(HOME_ID))
					.thenReturn(Optional.of(participant(HOME_ID, "Bank", ParticipantType.BACK_OFFICE, true)));

			assertThatThrownBy(() -> service.grantAccess(TARGET_USER_ID, COMPANY_ID, Set.of()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Only client users");

			verify(auditEventPublisher).publishDenied(eq(AuditAction.PROFILE_ACCESS_GRANTED), anyString(), any());
			verify(linkRepository, never()).saveAndFlush(any());
		}

		@Test
		void unknownTargetProfileIsRefusedAndAudited() {

			homeAndTargetExist();
			when(participantService.get(COMPANY_ID)).thenReturn(Optional.empty());

			assertThatThrownBy(() -> service.grantAccess(TARGET_USER_ID, COMPANY_ID, Set.of()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Profile not found");

			verify(auditEventPublisher).publishDenied(eq(AuditAction.PROFILE_ACCESS_GRANTED), anyString(), any());
			verify(linkRepository, never()).saveAndFlush(any());
		}

		@Test
		void backOfficeTargetProfileIsRefusedAndAudited() {

			homeAndTargetExist();
			when(participantService.get(COMPANY_ID))
					.thenReturn(Optional.of(participant(COMPANY_ID, "Bank", ParticipantType.BACK_OFFICE, true)));

			assertThatThrownBy(() -> service.grantAccess(TARGET_USER_ID, COMPANY_ID, Set.of()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Back office participants cannot be linked");

			verify(auditEventPublisher).publishDenied(eq(AuditAction.PROFILE_ACCESS_GRANTED), anyString(), any());
			verify(linkRepository, never()).saveAndFlush(any());
		}

		@Test
		void inactiveTargetProfileIsRefusedAndAudited() {

			homeAndTargetExist();
			when(participantService.get(COMPANY_ID))
					.thenReturn(Optional.of(participant(COMPANY_ID, "Beta Corp", ParticipantType.CORPORATE, false)));

			assertThatThrownBy(() -> service.grantAccess(TARGET_USER_ID, COMPANY_ID, Set.of()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("not active");

			verify(auditEventPublisher).publishDenied(eq(AuditAction.PROFILE_ACCESS_GRANTED), anyString(), any());
			verify(linkRepository, never()).saveAndFlush(any());
		}

		@Test
		void ownHomeProfileCannotBeLinked() {

			homeAndTargetExist();

			assertThatThrownBy(() -> service.grantAccess(TARGET_USER_ID, HOME_ID, Set.of()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("default profile");

			verify(auditEventPublisher).publishDenied(eq(AuditAction.PROFILE_ACCESS_GRANTED), anyString(), any());
			verify(linkRepository, never()).saveAndFlush(any());
		}

		/**
		 * A suspended link is still a link: reactivate it, never insert a competing second mandate.
		 */
		@Test
		void existingSuspendedLinkIsRefusedAndAudited() {

			homeAndTargetExist();
			when(linkRepository.findFirstByUserIdAndParticipantId(TARGET_USER_ID, COMPANY_ID))
					.thenReturn(Optional.of(link(LINK_ID, COMPANY_ID, false)));

			assertThatThrownBy(() -> service.grantAccess(TARGET_USER_ID, COMPANY_ID, Set.of()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("already linked");

			verify(auditEventPublisher).publishDenied(eq(AuditAction.PROFILE_ACCESS_GRANTED), anyString(), any());
			verify(linkRepository, never()).saveAndFlush(any());
		}
	}

	@Nested
	@DisplayName("updateAccess()")
	class UpdateLinkPermissions {

		@Test
		void resolvesSavesAndRecordsBothSides() throws Exception {

			UserProfileAccess existing = link(LINK_ID, COMPANY_ID, true);
			when(linkRepository.findById(LINK_ID)).thenReturn(Optional.of(existing));
			when(participantService.get(COMPANY_ID))
					.thenReturn(Optional.of(participant(COMPANY_ID, "Beta Corp", ParticipantType.CORPORATE, true)));

			Set<Permission> updated = TestFixtures.permissionSet(SystemPermission.ROLE_CLIENT,
					SystemPermission.ROLE_CLIENT_VIEW_TRANSACTIONS);
			when(permissionService.resolveClientPermissions(Set.of("VIEW_TRANSACTIONS"))).thenReturn(updated);

			ProfileAccessDto dto = service.updateAccess(TARGET_USER_ID, LINK_ID, Set.of("VIEW_TRANSACTIONS"));

			assertThat(existing.getPermissions()).isEqualTo(updated);
			verify(linkRepository).saveAndFlush(existing);
			assertThat(dto.getPermissions()).containsExactly("VIEW_TRANSACTIONS");

			verify(auditEventPublisher).publishChange(
					AuditAction.PROFILE_ACCESS_CHANGED, "ProfileAccess", LINK_ID,
					Map.of("permissions", "ROLE_CLIENT, ROLE_CLIENT_ACCOUNT_BALANCE"),
					Map.of("permissions", "ROLE_CLIENT, ROLE_CLIENT_VIEW_TRANSACTIONS"));
		}

		@Test
		void unknownLinkIsRefusedAndAudited() {

			when(linkRepository.findById("missing")).thenReturn(Optional.empty());

			assertThatThrownBy(() -> service.updateAccess(TARGET_USER_ID, "missing", Set.of()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Profile access not found");

			verify(auditEventPublisher).publishDenied(
					eq(AuditAction.PROFILE_ACCESS_CHANGED), anyString(), any());
			verify(linkRepository, never()).saveAndFlush(any());
		}

		/**
		 * Broken access control. The URL names the user whose access is being changed; the linkId is just a
		 * row id the browser sent us. Without the ownership check a stale, mistyped or replayed linkId
		 * silently rewrites a DIFFERENT person's authority to move money — and returns 200 while the
		 * operator is still looking at the page of the user they thought they were editing.
		 */
		@Test
		void linkBelongingToAnotherUserIsRefusedAndAudited() throws Exception {

			when(linkRepository.findById(LINK_ID))
					.thenReturn(Optional.of(link(LINK_ID, OTHER_USER_ID, COMPANY_ID, true)));

			assertThatThrownBy(() -> service.updateAccess(TARGET_USER_ID, LINK_ID, Set.of("VIEW_TRANSACTIONS")))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("does not belong to this user");

			verify(auditEventPublisher).publishDenied(
					eq(AuditAction.PROFILE_ACCESS_CHANGED), anyString(), any());
			verify(linkRepository, never()).saveAndFlush(any());
			verify(permissionService, never()).resolveClientPermissions(any());
		}
	}

	@Nested
	@DisplayName("setAccessActive()")
	class SetLinkActive {

		private UserProfileAccess persisted(boolean active) {

			UserProfileAccess existing = link(LINK_ID, COMPANY_ID, active);
			when(linkRepository.findById(LINK_ID)).thenReturn(Optional.of(existing));
			lenient().when(participantService.get(COMPANY_ID))
					.thenReturn(Optional.of(participant(COMPANY_ID, "Beta Corp", ParticipantType.CORPORATE, true)));
			return existing;
		}

		@Test
		void suspendingPersistsFlagAndAuditsSuspension() {

			UserProfileAccess existing = persisted(true);

			ProfileAccessDto dto = service.setAccessActive(TARGET_USER_ID, LINK_ID, false);

			assertThat(existing.isActive()).isFalse();
			assertThat(dto.isActive()).isFalse();
			verify(linkRepository).saveAndFlush(existing);

			Map<String, Object> details = capturedSuccessDetails(AuditAction.PROFILE_ACCESS_SUSPENDED);
			assertThat(details).containsEntry("active", false).containsEntry("profileName", "Beta Corp");
		}

		@Test
		void reactivatingPersistsFlagAndAuditsReactivation() {

			UserProfileAccess existing = persisted(false);

			ProfileAccessDto dto = service.setAccessActive(TARGET_USER_ID, LINK_ID, true);

			assertThat(existing.isActive()).isTrue();
			assertThat(dto.isActive()).isTrue();
			verify(linkRepository).saveAndFlush(existing);

			Map<String, Object> details = capturedSuccessDetails(AuditAction.PROFILE_ACCESS_RESTORED);
			assertThat(details).containsEntry("active", true);
		}

		@Test
		void unknownLinkIsRefusedAndAudited() {

			when(linkRepository.findById("missing")).thenReturn(Optional.empty());

			assertThatThrownBy(() -> service.setAccessActive(TARGET_USER_ID, "missing", false))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Profile access not found");

			verify(auditEventPublisher).publishDenied(
					eq(AuditAction.PROFILE_ACCESS_SUSPENDED), anyString(), any());
			verify(linkRepository, never()).saveAndFlush(any());
		}

		/**
		 * Broken access control — see updateAccess: suspending or restoring the WRONG person's link is the
		 * same class of bug. A stale linkId must never reach across to another user's mandate and return 200.
		 */
		@Test
		void linkBelongingToAnotherUserIsRefusedAndAudited() {

			UserProfileAccess theirs = link(LINK_ID, OTHER_USER_ID, COMPANY_ID, true);
			when(linkRepository.findById(LINK_ID)).thenReturn(Optional.of(theirs));

			assertThatThrownBy(() -> service.setAccessActive(TARGET_USER_ID, LINK_ID, false))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("does not belong to this user");

			assertThat(theirs.isActive()).isTrue();   // untouched
			verify(auditEventPublisher).publishDenied(
					eq(AuditAction.PROFILE_ACCESS_SUSPENDED), anyString(), any());
			verify(linkRepository, never()).saveAndFlush(any());
		}
	}

	@Nested
	@DisplayName("revokeAccess()")
	class RevokeAccess {

		@Test
		void softDeletesAndAuditsBeforeTheRowLeaves() {

			UserProfileAccess existing = link(LINK_ID, COMPANY_ID, true);
			when(linkRepository.findById(LINK_ID)).thenReturn(Optional.of(existing));
			when(participantService.get(COMPANY_ID))
					.thenReturn(Optional.of(participant(COMPANY_ID, "Beta Corp", ParticipantType.CORPORATE, true)));

			// The audit record must be able to name the permissions the link carried — capture at publish
			// time, i.e. while the row is still live.
			ArgumentCaptor<Map<String, Object>> details = ArgumentCaptor.forClass(Map.class);
			ArgumentCaptor<UserProfileAccess> saved = ArgumentCaptor.forClass(UserProfileAccess.class);

			service.revokeAccess(TARGET_USER_ID, LINK_ID);

			verify(auditEventPublisher).publishSuccess(eq(AuditAction.PROFILE_ACCESS_REMOVED), eq("ProfileAccess"),
					eq(LINK_ID), details.capture());
			assertThat(details.getValue()).containsEntry("profileName", "Beta Corp");
			assertThat(details.getValue().get("permissions").toString()).contains("ROLE_CLIENT_ACCOUNT_BALANCE");

			verify(linkRepository).saveAndFlush(saved.capture());
			assertThat(saved.getValue().getDeleted()).isNotNull();
			verify(linkRepository, never()).delete(any(UserProfileAccess.class));
		}

		@Test
		void unknownLinkIsRefusedAndAudited() {

			when(linkRepository.findById("missing")).thenReturn(Optional.empty());

			assertThatThrownBy(() -> service.revokeAccess(TARGET_USER_ID, "missing"))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Profile access not found");

			verify(auditEventPublisher).publishDenied(eq(AuditAction.PROFILE_ACCESS_REMOVED), anyString(), any());
			verify(linkRepository, never()).saveAndFlush(any());
		}

		/**
		 * Broken access control — the most damaging of the three: revoking on a stale linkId would strip a
		 * DIFFERENT person of their access to a profile entirely, and report success on the page of the user
		 * the operator meant to change.
		 */
		@Test
		void linkBelongingToAnotherUserIsRefusedAndAudited() {

			UserProfileAccess theirs = link(LINK_ID, OTHER_USER_ID, COMPANY_ID, true);
			when(linkRepository.findById(LINK_ID)).thenReturn(Optional.of(theirs));

			assertThatThrownBy(() -> service.revokeAccess(TARGET_USER_ID, LINK_ID))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("does not belong to this user");

			assertThat(theirs.getDeleted()).isNull();   // their access survives
			verify(auditEventPublisher).publishDenied(eq(AuditAction.PROFILE_ACCESS_REMOVED), anyString(), any());
			verify(auditEventPublisher, never()).publishSuccess(any(), anyString(), anyString(), any());
			verify(linkRepository, never()).saveAndFlush(any());
		}
	}

	@Nested
	@DisplayName("getProfileAccess() / getSwitchableProfiles()")
	class ProfileLists {

		private void homeUserExists() {

			User user = clientUser();
			user.setPermissions(TestFixtures.permissionSet(SystemPermission.ROLE_CLIENT,
					SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION));
			when(userRepository.findById(TARGET_USER_ID)).thenReturn(Optional.of(user));
			when(participantService.get(HOME_ID))
					.thenReturn(Optional.of(participant(HOME_ID, "Home Corp", ParticipantType.CORPORATE, true)));
		}

		@Test
		void homeComesFirstThenLinksByNameIncludingSuspended() {

			homeUserExists();

			UserProfileAccess zulu = link("link-z", "participant-z", true);
			UserProfileAccess alpha = link("link-a", "participant-a", false);   // suspended, still listed

			when(linkRepository.findAllByUserId(TARGET_USER_ID)).thenReturn(List.of(zulu, alpha));
			when(participantService.get("participant-z"))
					.thenReturn(Optional.of(participant("participant-z", "Zulu Ltd", ParticipantType.CORPORATE,
							true)));
			when(participantService.get("participant-a"))
					.thenReturn(Optional.of(participant("participant-a", "Alpha Ltd", ParticipantType.INDIVIDUAL,
							true)));

			List<ProfileAccessDto> profiles = service.getProfileAccess(TARGET_USER_ID);

			assertThat(profiles).extracting(ProfileAccessDto::getParticipantName)
					.containsExactly("Home Corp", "Alpha Ltd", "Zulu Ltd");

			ProfileAccessDto home = profiles.get(0);
			assertThat(home.isHome()).isTrue();
			assertThat(home.getLinkId()).isNull();
			assertThat(home.isActive()).isTrue();
			assertThat(home.getPermissions()).containsExactly("APPROVE_TRANSACTION");

			assertThat(profiles.get(1).isActive()).isFalse();   // suspended link is listed, but not switchable
			assertThat(profiles.get(2).isActive()).isTrue();
		}

		@Test
		void switchableListsHomePlusActiveLinksOnly() {

			homeUserExists();

			when(linkRepository.findAllByUserIdAndActiveTrue(TARGET_USER_ID))
					.thenReturn(List.of(link(LINK_ID, COMPANY_ID, true)));
			when(participantService.get(COMPANY_ID))
					.thenReturn(Optional.of(participant(COMPANY_ID, "Beta Corp", ParticipantType.CORPORATE, true)));

			List<ProfileAccessDto> profiles = service.getSwitchableProfiles(TARGET_USER_ID);

			assertThat(profiles).extracting(ProfileAccessDto::getParticipantName)
					.containsExactly("Home Corp", "Beta Corp");
			assertThat(profiles).allMatch(ProfileAccessDto::isActive);
			verify(linkRepository, never()).findAllByUserId(anyString());
		}

		@Test
		void unknownUserYieldsEmptyList() {

			when(userRepository.findById("missing")).thenReturn(Optional.empty());
			when(linkRepository.findAllByUserId("missing")).thenReturn(List.of());

			assertThat(service.getProfileAccess("missing")).isEmpty();
		}
	}

	@Nested
	@DisplayName("getProfileOverview()")
	class ProfileOverview {

		/**
		 * The pending-approvals count exists to tell an approver where the work is. A user who cannot approve
		 * at a profile must not be given one: it is noise to them, and it discloses how busy a profile is to
		 * someone with no authority over it.
		 */
		@Test
		void pendingCountIsOnlyLoadedWhereTheUserCanApprove() {

			// Home: full signatory (can approve). Linked profile: view-only.
			User user = clientUser();
			user.setPermissions(TestFixtures.permissionSet(SystemPermission.ROLE_CLIENT,
					SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION));
			when(userRepository.findById(TARGET_USER_ID)).thenReturn(Optional.of(user));
			when(participantService.get(HOME_ID))
					.thenReturn(Optional.of(participant(HOME_ID, "Home Corp", ParticipantType.CORPORATE, true)));

			UserProfileAccess viewOnly = link(LINK_ID, COMPANY_ID, true);
			viewOnly.setPermissions(TestFixtures.permissionSet(SystemPermission.ROLE_CLIENT,
					SystemPermission.ROLE_CLIENT_ACCOUNT_BALANCE));

			when(linkRepository.findAllByUserIdAndActiveTrue(TARGET_USER_ID)).thenReturn(List.of(viewOnly));
			when(participantService.get(COMPANY_ID))
					.thenReturn(Optional.of(participant(COMPANY_ID, "Beta Corp", ParticipantType.CORPORATE, true)));

			when(clientAccountService.getNumberOfAccounts(HOME_ID)).thenReturn(3L);
			when(clientAccountService.getNumberOfAccounts(COMPANY_ID)).thenReturn(1L);
			when(queuedActionRepository.countAllByClientIdAndStatusNotIn(eq(HOME_ID), any())).thenReturn(7L);

			List<ProfileAccessDto> overview = service.getProfileOverview(TARGET_USER_ID);

			ProfileAccessDto home = overview.get(0);
			assertThat(home.isCanApprove()).isTrue();
			assertThat(home.getPendingApprovals()).isEqualTo(7L);
			assertThat(home.getAccountCount()).isEqualTo(3);

			ProfileAccessDto linked = overview.get(1);
			assertThat(linked.isCanApprove()).isFalse();
			assertThat(linked.getPendingApprovals()).isNull();
			assertThat(linked.getAccountCount()).isEqualTo(1);

			// Not merely hidden — never asked for.
			verify(queuedActionRepository, never()).countAllByClientIdAndStatusNotIn(eq(COMPANY_ID), any());
		}
	}

	@Nested
	@DisplayName("findActiveAccess()")
	class FindActiveLink {

		@Test
		void activeLinkIsReturned() {

			UserProfileAccess active = link(LINK_ID, COMPANY_ID, true);
			when(linkRepository.findFirstByUserIdAndParticipantId(TARGET_USER_ID, COMPANY_ID))
					.thenReturn(Optional.of(active));

			assertThat(service.findActiveAccess(TARGET_USER_ID, COMPANY_ID)).contains(active);
		}

		/**
		 * A suspended link exists, but must never authorise a switch.
		 */
		@Test
		void suspendedLinkIsNotReturned() {

			when(linkRepository.findFirstByUserIdAndParticipantId(TARGET_USER_ID, COMPANY_ID))
					.thenReturn(Optional.of(link(LINK_ID, COMPANY_ID, false)));

			assertThat(service.findActiveAccess(TARGET_USER_ID, COMPANY_ID)).isEmpty();
		}

		@Test
		void missingLinkIsEmpty() {

			when(linkRepository.findFirstByUserIdAndParticipantId(TARGET_USER_ID, COMPANY_ID))
					.thenReturn(Optional.empty());

			assertThat(service.findActiveAccess(TARGET_USER_ID, COMPANY_ID)).isEmpty();
		}
	}


	@Nested
	@DisplayName("findPossibleDuplicateUsers()")
	class Duplicates {

		private User candidate(String id, String email, String msisdn) {

			User user = User.builder()
					.firstName("Jane")
					.lastName("Doe")
					.email(email)
					.msisdn(msisdn)
					.active(true)
					.participantId(COMPANY_ID)
					.build();
			user.setId(id);
			return user;
		}

		@Test
		void matchesOnEmailCaseInsensitivelyAndOnMsisdn() {

			User user = clientUser();   // john.smith@example.com / 263771234567
			when(userRepository.findById(TARGET_USER_ID)).thenReturn(Optional.of(user));

			User self = candidate(TARGET_USER_ID, "john.smith@example.com", "263771234567");
			User emailMatch = candidate("dup-email", "JOHN.SMITH@EXAMPLE.COM", "263779999999");
			User msisdnMatch = candidate("dup-msisdn", "other@example.com", "263771234567");
			User noMatch = candidate("stranger", "someone@example.com", "263770000000");

			when(userRepository.findAllByParticipantId(COMPANY_ID))
					.thenReturn(List.of(self, emailMatch, msisdnMatch, noMatch));

			List<DuplicateUserDto> duplicates = service.findPossibleDuplicateUsers(TARGET_USER_ID, COMPANY_ID);

			assertThat(duplicates).extracting(DuplicateUserDto::getUserId)
					.containsExactlyInAnyOrder("dup-email", "dup-msisdn");

			assertThat(duplicates).filteredOn(d -> "dup-email".equals(d.getUserId())).singleElement()
					.satisfies(d -> {
						assertThat(d.isMatchedOnEmail()).isTrue();
						assertThat(d.isMatchedOnMsisdn()).isFalse();
						assertThat(d.getFullName()).isEqualTo("Jane Doe");
						assertThat(d.isActive()).isTrue();
					});

			assertThat(duplicates).filteredOn(d -> "dup-msisdn".equals(d.getUserId())).singleElement()
					.satisfies(d -> {
						assertThat(d.isMatchedOnEmail()).isFalse();
						assertThat(d.isMatchedOnMsisdn()).isTrue();
					});
		}

		@Test
		void unknownUserYieldsEmptyList() {

			when(userRepository.findById("missing")).thenReturn(Optional.empty());

			assertThat(service.findPossibleDuplicateUsers("missing", COMPANY_ID)).isEmpty();
			verify(userRepository, never()).findAllByParticipantId(anyString());
		}
	}
}
