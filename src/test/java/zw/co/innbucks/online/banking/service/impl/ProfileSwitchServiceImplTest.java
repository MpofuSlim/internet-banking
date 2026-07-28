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
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.dto.ProfileAccessDto;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.domain.model.Role;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.domain.model.UserProfileAccess;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.repository.UserRepository;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.SessionStatus;
import zw.co.innbucks.online.banking.service.UserProfileAccessService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;
import zw.co.innbucks.online.banking.util.ServiceUtils;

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
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProfileSwitchServiceImplTest {

	/** The seated session's own profile — see TestFixtures.authenticatedUser(). */
	private static final String HOME_ID    = TestFixtures.PARTICIPANT_ID;
	private static final String COMPANY_ID = "participant-beta";
	private static final String USER_ID    = TestFixtures.USER_ID;

	@Mock private UserRepository             userRepository;
	@Mock private ParticipantService         participantService;
	@Mock private UserProfileAccessService profileAccessService;
	@Mock private UserService                userService;
	@Mock private ClientFeatureService       clientFeatureService;
	@Mock private AuditEventPublisher        auditEventPublisher;

	private ProfileSwitchServiceImpl service;

	@BeforeEach
	void setUp() {

		MockSecurityContext.setDefaultUser();   // participantId = HOME_ID, authorities include INITIATE_TRANSACTION

		service = new ProfileSwitchServiceImpl(userRepository, participantService, profileAccessService, userService,
				clientFeatureService, auditEventPublisher);

		lenient().when(clientFeatureService.isEnabled(eq(ClientFeature.MULTI_PROFILE_ACCESS), anyString()))
				.thenReturn(true);

		// buildPrincipal is the real seam between the mandate chosen by the gate and the authorities that land
		// on the session. Delegate to the real authority builder so the privilege-bleed assertion below is
		// proving the impl's choice of permission set, not a hardcoded stub.
		lenient().when(userService.buildPrincipal(any(User.class), any(Participant.class), any(), any()))
				.thenAnswer(invocation -> {
					User user = invocation.getArgument(0);
					Participant participant = invocation.getArgument(1);
					Set<Permission> permissions = invocation.getArgument(2);
					Set<Role> roles = invocation.getArgument(3);

					return AuthenticatedUser.builder()
							.id(user.getId())
							.username("jsmith")
							.participantId(participant.getId())
							.participantName(participant.getName())
							.homeParticipantId(user.getParticipantId())
							.isEnabled(true)
							.isAccountNonLocked(true)
							.isAccountNonExpired(true)
							.isCredentialsNonExpired(true)
							.authorities(ServiceUtils.getAuthorities(permissions, roles))
							.build();
				});
	}

	@AfterEach
	void tearDown() {

		MockSecurityContext.clear();
	}

	// ----- fixtures -----

	/** The home mandate: a full signatory at their own profile. */
	private User homeUser() {

		User user = TestFixtures.user();   // id = USER_ID, participantId = HOME_ID
		user.setPermissions(TestFixtures.permissionSet(SystemPermission.ROLE_CLIENT,
				SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION,
				SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION));
		return user;
	}

	private Participant participant(String id, String name, boolean active) {

		Participant participant = Participant.builder()
				.name(name)
				.participantType(ParticipantType.CORPORATE)
				.active(active)
				.build();
		participant.setId(id);
		return participant;
	}

	/** The link mandate: view-only at the other profile — deliberately a strict subset of home. */
	private UserProfileAccess viewOnlyLink() {

		UserProfileAccess link = UserProfileAccess.builder()
				.userId(USER_ID)
				.participantId(COMPANY_ID)
				.permissions(TestFixtures.permissionSet(SystemPermission.ROLE_CLIENT,
						SystemPermission.ROLE_CLIENT_ACCOUNT_BALANCE))
				.active(true)
				.build();
		link.setId("link-1");
		return link;
	}

	/**
	 * The seated session as it stands AFTER a switch: acting at Beta Corp on the link's view-only mandate,
	 * still carrying its own profile as home. This is the state the live-session guard has to police.
	 */
	private AuthenticatedUser switchedIn() {

		AuthenticatedUser user = TestFixtures.authenticatedUser();
		user.setParticipantId(COMPANY_ID);
		user.setParticipantName("Beta Corp");
		user.setHomeParticipantId(HOME_ID);
		user.setAuthorities(List.of(
				new SimpleGrantedAuthority(SystemPermission.ROLE_CLIENT.name()),
				new SimpleGrantedAuthority(SystemPermission.ROLE_CLIENT_ACCOUNT_BALANCE.name())));
		return MockSecurityContext.setCurrentUser(user);
	}

	private AuthenticatedUser currentPrincipal() {

		return (AuthenticatedUser) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
	}

	private List<String> currentAuthorities() {

		return SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
				.map(GrantedAuthority::getAuthority)
				.toList();
	}

	@SuppressWarnings("unchecked")
	private Map<String, Object> capturedSuccessDetails() {

		ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
		verify(auditEventPublisher).publishSuccess(eq(AuditAction.PROFILE_SWITCHED), eq("User"), eq(USER_ID),
				captor.capture());
		return captor.getValue();
	}

	@Nested
	@DisplayName("switchProfile() — into a linked profile")
	class SwitchToLinkedProfile {

		private void linkedProfileExists() {

			when(userRepository.findById(USER_ID)).thenReturn(Optional.of(homeUser()));
			when(participantService.get(COMPANY_ID)).thenReturn(Optional.of(participant(COMPANY_ID, "Beta Corp", true)));
			when(profileAccessService.findActiveAccess(USER_ID, COMPANY_ID)).thenReturn(Optional.of(viewOnlyLink()));
		}

		@Test
		void reissuesThePrincipalAtTheTargetProfileKeepingHomeOnIt() {

			linkedProfileExists();

			ProfileAccessDto dto = service.switchProfile(COMPANY_ID);

			AuthenticatedUser principal = currentPrincipal();
			assertThat(principal.getParticipantId()).isEqualTo(COMPANY_ID);
			assertThat(principal.getParticipantName()).isEqualTo("Beta Corp");
			// The user's OWN profile must survive the switch — it is what "switch back home" resolves against.
			assertThat(principal.getHomeParticipantId()).isEqualTo(HOME_ID);
			assertThat(principal.getId()).isEqualTo(USER_ID);

			assertThat(dto.getParticipantId()).isEqualTo(COMPANY_ID);
			assertThat(dto.getParticipantName()).isEqualTo("Beta Corp");
			assertThat(dto.isHome()).isFalse();
			assertThat(dto.isActive()).isTrue();
		}

		/**
		 * THE privilege-bleed test. A full signatory at home holds a view-only link at Beta Corp: after the
		 * switch the session must carry the LINK's mandate alone. If the home mandate were unioned in — or the
		 * old authentication left in place — ROLE_CLIENT_INITIATE_TRANSACTION would still be on the session and
		 * the user could move Beta Corp's money on a link that only lets them look at it.
		 */
		@Test
		void authoritiesComeFromTheLinkAloneAndNeverFromHome() {

			linkedProfileExists();

			// The seated session (pre-switch) really does hold the home-only permission — otherwise its absence
			// afterwards would prove nothing.
			assertThat(currentAuthorities()).contains(SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION.name());

			service.switchProfile(COMPANY_ID);

			assertThat(currentAuthorities()).containsExactlyInAnyOrder(
					SystemPermission.ROLE_CLIENT.name(),
					SystemPermission.ROLE_CLIENT_ACCOUNT_BALANCE.name());

			assertThat(currentAuthorities()).doesNotContain(
					SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION.name(),
					SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION.name());

			// Same claim, asserted on the principal the SecurityContext actually hands to @PreAuthorize.
			assertThat(currentPrincipal().getAuthorities()).extracting(GrantedAuthority::getAuthority)
					.doesNotContain(SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION.name());
		}

		@Test
		void buildsThePrincipalWithTheLinkPermissionsAndNoRoles() {

			linkedProfileExists();

			service.switchProfile(COMPANY_ID);

			ArgumentCaptor<Set<Permission>> permissions = ArgumentCaptor.forClass(Set.class);
			ArgumentCaptor<Set<Role>> roles = ArgumentCaptor.forClass(Set.class);
			verify(userService).buildPrincipal(any(User.class), any(Participant.class),
					permissions.capture(), roles.capture());

			assertThat(permissions.getValue()).extracting(p -> p.getName().name())
					.containsExactlyInAnyOrder(SystemPermission.ROLE_CLIENT.name(),
							SystemPermission.ROLE_CLIENT_ACCOUNT_BALANCE.name());
			assertThat(roles.getValue()).isEmpty();
		}

		@Test
		void auditsTheSwitchWithBothSides() {

			linkedProfileExists();

			service.switchProfile(COMPANY_ID);

			Map<String, Object> details = capturedSuccessDetails();
			assertThat(details).containsEntry("fromParticipantId", HOME_ID)
					.containsEntry("fromProfileName", "Acme Corp")
					.containsEntry("toParticipantId", COMPANY_ID)
					.containsEntry("toProfileName", "Beta Corp")
					.containsEntry("home", false);
		}
	}

	@Nested
	@DisplayName("switchProfile() — back home")
	class SwitchHome {

		/** Home restores the mandate on the USER row in full — no link is consulted at all. */
		@Test
		void restoresTheHomeMandateWithoutALink() {

			when(userRepository.findById(USER_ID)).thenReturn(Optional.of(homeUser()));
			when(participantService.get(HOME_ID)).thenReturn(Optional.of(participant(HOME_ID, "Acme Corp", true)));

			ProfileAccessDto dto = service.switchProfile(HOME_ID);

			assertThat(dto.isHome()).isTrue();
			assertThat(dto.getParticipantId()).isEqualTo(HOME_ID);

			AuthenticatedUser principal = currentPrincipal();
			assertThat(principal.getParticipantId()).isEqualTo(HOME_ID);
			assertThat(principal.getHomeParticipantId()).isEqualTo(HOME_ID);

			assertThat(currentAuthorities()).containsExactlyInAnyOrder(
					SystemPermission.ROLE_CLIENT.name(),
					SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION.name(),
					SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION.name());

			verify(profileAccessService, never()).findActiveAccess(anyString(), anyString());

			Map<String, Object> details = capturedSuccessDetails();
			assertThat(details).containsEntry("home", true).containsEntry("toParticipantId", HOME_ID);
		}
	}

	@Nested
	@DisplayName("switchProfile() — refusals")
	class Refusals {

		/** Every refusal must audit DENIED and leave the session exactly where it was standing. */
		private void assertRefused(String reason) {

			assertThatThrownBy(() -> service.switchProfile(COMPANY_ID))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining(reason);

			verify(auditEventPublisher).publishDenied(eq(AuditAction.PROFILE_SWITCHED), anyString(), any());
			verify(auditEventPublisher, never()).publishSuccess(any(), anyString(), anyString(), any());

			// The session did NOT move: still the default profile, still the home authorities.
			assertThat(currentPrincipal().getParticipantId()).isEqualTo(HOME_ID);
			assertThat(currentAuthorities()).contains(SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION.name());
		}

		@Test
		void featureOffIsRefused() {

			when(clientFeatureService.isEnabled(eq(ClientFeature.MULTI_PROFILE_ACCESS), anyString()))
					.thenReturn(false);

			assertRefused("not enabled");
			verify(userRepository, never()).findById(anyString());
		}

		/** IDOR: a participantId the caller simply made up, with no link of any kind behind it. */
		@Test
		void profileWithNoLinkForThisUserIsRefused() {

			when(userRepository.findById(USER_ID)).thenReturn(Optional.of(homeUser()));
			when(participantService.get(COMPANY_ID)).thenReturn(Optional.of(participant(COMPANY_ID, "Beta Corp", true)));
			when(profileAccessService.findActiveAccess(USER_ID, COMPANY_ID)).thenReturn(Optional.empty());

			assertRefused("No active access to this profile");
		}

		/** A suspended link still exists — findActiveAccess filters it out, and the switch must stop dead. */
		@Test
		void suspendedLinkIsRefused() {

			when(userRepository.findById(USER_ID)).thenReturn(Optional.of(homeUser()));
			when(participantService.get(COMPANY_ID)).thenReturn(Optional.of(participant(COMPANY_ID, "Beta Corp", true)));
			// findActiveAccess already applies the active filter; a suspended row is indistinguishable from none.
			when(profileAccessService.findActiveAccess(USER_ID, COMPANY_ID)).thenReturn(Optional.empty());

			assertRefused("No active access to this profile");
			verify(userService, never()).buildPrincipal(any(), any(), any(), any());
		}

		@Test
		void unknownProfileIsRefused() {

			when(userRepository.findById(USER_ID)).thenReturn(Optional.of(homeUser()));
			when(participantService.get(COMPANY_ID)).thenReturn(Optional.empty());

			assertRefused("Profile not found");
		}

		@Test
		void inactiveProfileIsRefused() {

			when(userRepository.findById(USER_ID)).thenReturn(Optional.of(homeUser()));
			when(participantService.get(COMPANY_ID))
					.thenReturn(Optional.of(participant(COMPANY_ID, "Beta Corp", false)));

			assertRefused("Profile is not active");
			verify(profileAccessService, never()).findActiveAccess(anyString(), anyString());
		}

		@Test
		void unknownUserIsRefused() {

			when(userRepository.findById(USER_ID)).thenReturn(Optional.empty());

			assertRefused("User not found");
		}

		/**
		 * A session outlives the account behind it. Deactivating a user must stop them switching profiles
		 * there and then — not merely at their next login, whenever that happens to be.
		 */
		@Test
		void deactivatedUserIsRefused() {

			User user = homeUser();
			user.setActive(false);
			when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));

			assertRefused("User is not active");

			verify(participantService, never()).get(anyString());
			verify(userService, never()).buildPrincipal(any(), any(), any(), any());
		}

		@Test
		void noSessionIsRefused() {

			MockSecurityContext.clear();

			assertThatThrownBy(() -> service.switchProfile(COMPANY_ID))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("No active session");

			// Nothing to audit against — there is no user, no IP, no session to name.
			verify(auditEventPublisher, never()).publishDenied(any(), anyString(), any());
			verify(userRepository, never()).findById(anyString());
		}
	}

	/**
	 * The live-session guard. A switch builds the session's authorities once; revoking the access afterwards
	 * changes a database row, not the session sitting on it. Without this re-check, the person whose access
	 * was just suspended keeps acting at that profile — with the full mandate they were given — until they
	 * happen to log out. Every request through a switched-in session asks this question again.
	 */
	@Nested
	@DisplayName("isActiveProfileStillPermitted()")
	class ActiveProfileStillPermitted {

		/** Acting as yourself is not access anyone can withdraw here — and must not cost a query to say so. */
		@Test
		void actingAtOwnProfileIsAlwaysPermittedWithoutTouchingTheDatabase() {

			AuthenticatedUser home = TestFixtures.authenticatedUser();
			home.setHomeParticipantId(HOME_ID);          // == participantId
			MockSecurityContext.setCurrentUser(home);

			assertThat(service.isActiveProfileStillPermitted()).isTrue();

			// Not merely cheap — never asked. This runs on every request of every session in the app.
			verifyNoInteractions(userRepository, participantService, profileAccessService, clientFeatureService);
		}

		@Test
		void switchedInSessionWithLiveAccessIsPermitted() {

			switchedIn();

			when(userRepository.findById(USER_ID)).thenReturn(Optional.of(homeUser()));
			when(participantService.get(COMPANY_ID))
					.thenReturn(Optional.of(participant(COMPANY_ID, "Beta Corp", true)));
			when(profileAccessService.findActiveAccess(USER_ID, COMPANY_ID))
					.thenReturn(Optional.of(viewOnlyLink()));

			assertThat(service.isActiveProfileStillPermitted()).isTrue();
		}

		/** Turning the feature off must evict the sessions already standing in someone else's profile. */
		@Test
		void featureTurnedOffRevokesASwitchedInSession() {

			switchedIn();

			when(clientFeatureService.isEnabled(eq(ClientFeature.MULTI_PROFILE_ACCESS), anyString()))
					.thenReturn(false);

			assertThat(service.isActiveProfileStillPermitted()).isFalse();
			verify(userRepository, never()).findById(anyString());
		}

		@Test
		void deactivatedUserIsNoLongerPermitted() {

			switchedIn();

			User user = homeUser();
			user.setActive(false);
			when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));

			assertThat(service.isActiveProfileStillPermitted()).isFalse();
			verify(profileAccessService, never()).findActiveAccess(anyString(), anyString());
		}

		@Test
		void deactivatedTargetProfileIsNoLongerPermitted() {

			switchedIn();

			when(userRepository.findById(USER_ID)).thenReturn(Optional.of(homeUser()));
			when(participantService.get(COMPANY_ID))
					.thenReturn(Optional.of(participant(COMPANY_ID, "Beta Corp", false)));

			assertThat(service.isActiveProfileStillPermitted()).isFalse();
			verify(profileAccessService, never()).findActiveAccess(anyString(), anyString());
		}

		/**
		 * THE case the guard exists for: the access was suspended or revoked while the session was standing
		 * in the profile. findActiveAccess is empty for both, and both must end the session's stay.
		 */
		@Test
		void suspendedOrRevokedAccessIsNoLongerPermitted() {

			switchedIn();

			when(userRepository.findById(USER_ID)).thenReturn(Optional.of(homeUser()));
			when(participantService.get(COMPANY_ID))
					.thenReturn(Optional.of(participant(COMPANY_ID, "Beta Corp", true)));
			when(profileAccessService.findActiveAccess(USER_ID, COMPANY_ID)).thenReturn(Optional.empty());

			assertThat(service.isActiveProfileStillPermitted()).isFalse();
		}
	}

	/**
	 * The revocation guard, run on EVERY authenticated request.
	 *
	 * Session authentication builds the principal ONCE, at login, and never re-reads the database. Without this,
	 * deactivating a user, deleting them, or stripping a permission changes a row and nothing else: they sit on
	 * the mandate they signed in with all day — still approving payments after their authority was withdrawn —
	 * until they happen to log out. A revocation that only lands at logout is not a revocation. This is the check
	 * that makes it real.
	 */
	@Nested
	@DisplayName("revalidateSession()")
	class RevalidateSession {

		/** Seats a session acting as ITSELF, holding exactly the given authorities. */
		private void seatHomeSessionHolding(SystemPermission... held) {

			AuthenticatedUser principal = TestFixtures.authenticatedUser();
			principal.setHomeParticipantId(HOME_ID);   // == participantId, so the session is not switched
			principal.setAuthorities(ServiceUtils.getAuthorities(TestFixtures.permissionSet(held), Set.of()));
			MockSecurityContext.setCurrentUser(principal);
		}

		/** Seats a switched-in session at Beta Corp holding exactly the given authorities. */
		private void seatSwitchedSessionHolding(SystemPermission... held) {

			AuthenticatedUser principal = switchedIn();
			principal.setAuthorities(ServiceUtils.getAuthorities(TestFixtures.permissionSet(held), Set.of()));
			MockSecurityContext.setCurrentUser(principal);
		}

		/** The link as it stands NOW in the database, with whatever mandate it currently carries. */
		private UserProfileAccess linkGranting(SystemPermission... permissions) {

			UserProfileAccess link = UserProfileAccess.builder()
					.userId(USER_ID)
					.participantId(COMPANY_ID)
					.permissions(TestFixtures.permissionSet(permissions))
					.active(true)
					.build();
			link.setId("link-1");
			return link;
		}

		/** The user row as it stands NOW, with whatever mandate survives on it. */
		private User userGranting(SystemPermission... permissions) {

			User user = TestFixtures.user();
			user.setPermissions(TestFixtures.permissionSet(permissions));
			return user;
		}

		// ----- ACCOUNT_INVALID: the emergency stop -----

		/**
		 * A DELETED user reads as absent: the entity carries @Where(deleted is null), so findById returns empty
		 * for a soft-deleted row exactly as it does for one that never existed. Deletion and "no such user"
		 * collapse into the same answer, and both must end the session.
		 */
		@Test
		void missingOrSoftDeletedUserInvalidatesTheAccount() {

			when(userRepository.findById(USER_ID)).thenReturn(Optional.empty());

			assertThat(service.revalidateSession()).isEqualTo(SessionStatus.ACCOUNT_INVALID);

			verify(userService, never()).buildPrincipal(any(), any(), any(), any());
		}

		/** Deactivation must bite on the next request, not at the user's next login — whenever that may be. */
		@Test
		void deactivatedUserInvalidatesTheAccount() {

			User user = homeUser();
			user.setActive(false);
			when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));

			assertThat(service.revalidateSession()).isEqualTo(SessionStatus.ACCOUNT_INVALID);

			verify(userService, never()).buildPrincipal(any(), any(), any(), any());
		}

		// ----- NOT switched: policing the user's own mandate -----

		/**
		 * The overwhelmingly common case, and it runs on every single request: nothing changed, so the principal
		 * must NOT be needlessly torn down and rebuilt.
		 */
		@Test
		void unchangedHomeMandateIsValidAndDoesNotReissueThePrincipal() {

			seatHomeSessionHolding(SystemPermission.ROLE_CLIENT,
					SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION,
					SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);

			when(userRepository.findById(USER_ID)).thenReturn(Optional.of(homeUser()));

			assertThat(service.revalidateSession()).isEqualTo(SessionStatus.VALID);

			verify(userService, never()).buildPrincipal(any(), any(), any(), any());
		}

		/**
		 * THE headline test. The user signed in as a signatory; their APPROVE_TRANSACTION has since been taken
		 * away. The session must lose it on the very next request — otherwise they carry on approving payments
		 * on an authority the bank has already withdrawn.
		 */
		@Test
		void revokedPermissionIsStrippedFromTheLiveSession() {

			seatHomeSessionHolding(SystemPermission.ROLE_CLIENT,
					SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION,
					SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);

			// The seated session really does hold the doomed authority — otherwise its absence proves nothing.
			assertThat(currentAuthorities()).contains(SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION.name());

			// The row now says otherwise: APPROVE_TRANSACTION has been revoked since login.
			when(userRepository.findById(USER_ID)).thenReturn(Optional.of(userGranting(
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION)));
			when(participantService.get(HOME_ID)).thenReturn(Optional.of(participant(HOME_ID, "Acme Corp", true)));

			assertThat(service.revalidateSession()).isEqualTo(SessionStatus.MANDATE_REFRESHED);

			assertThat(currentAuthorities()).containsExactlyInAnyOrder(
					SystemPermission.ROLE_CLIENT.name(),
					SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION.name());
			assertThat(currentAuthorities())
					.doesNotContain(SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION.name());

			// Same claim, asserted on the principal the SecurityContext actually hands to @PreAuthorize.
			assertThat(currentPrincipal().getAuthorities()).extracting(GrantedAuthority::getAuthority)
					.doesNotContain(SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION.name());

			// They stay signed in, at their own profile — only the withdrawn authority is gone.
			assertThat(currentPrincipal().getParticipantId()).isEqualTo(HOME_ID);
		}

		/** A grant lands the same way, and just as promptly: no re-login to pick up a permission you were given. */
		@Test
		void grantedPermissionAppearsOnTheLiveSession() {

			seatHomeSessionHolding(SystemPermission.ROLE_CLIENT,
					SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION);

			// homeUser() carries the extra APPROVE_TRANSACTION the session does not yet know about.
			when(userRepository.findById(USER_ID)).thenReturn(Optional.of(homeUser()));
			when(participantService.get(HOME_ID)).thenReturn(Optional.of(participant(HOME_ID, "Acme Corp", true)));

			assertThat(service.revalidateSession()).isEqualTo(SessionStatus.MANDATE_REFRESHED);

			assertThat(currentAuthorities()).containsExactlyInAnyOrder(
					SystemPermission.ROLE_CLIENT.name(),
					SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION.name(),
					SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION.name());
		}

		// ----- SWITCHED: policing the borrowed profile -----

		/**
		 * The access that let them become this profile was withdrawn while they were standing in it. They are
		 * put back on their OWN profile — somewhere they are always entitled to be — rather than stranded.
		 */
		@Test
		void withdrawnAccessReturnsTheSessionToItsOwnProfile() {

			switchedIn();

			when(userRepository.findById(USER_ID)).thenReturn(Optional.of(homeUser()));
			when(participantService.get(COMPANY_ID))
					.thenReturn(Optional.of(participant(COMPANY_ID, "Beta Corp", true)));
			when(participantService.get(HOME_ID)).thenReturn(Optional.of(participant(HOME_ID, "Acme Corp", true)));
			// Suspended and revoked are indistinguishable here — findActiveAccess filters both out.
			when(profileAccessService.findActiveAccess(USER_ID, COMPANY_ID)).thenReturn(Optional.empty());

			assertThat(service.revalidateSession()).isEqualTo(SessionStatus.RETURNED_TO_OWN_PROFILE);

			AuthenticatedUser principal = currentPrincipal();
			assertThat(principal.getParticipantId()).isEqualTo(HOME_ID);
			assertThat(principal.getParticipantName()).isEqualTo("Acme Corp");
			assertThat(principal.getHomeParticipantId()).isEqualTo(HOME_ID);

			// Their own mandate comes back in full — the session is theirs again, not a stripped one.
			assertThat(currentAuthorities()).containsExactlyInAnyOrder(
					SystemPermission.ROLE_CLIENT.name(),
					SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION.name(),
					SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION.name());
		}

		/** Access alive, link mandate unchanged: leave the session entirely alone. */
		@Test
		void unchangedLinkMandateIsValidAndDoesNotReissueThePrincipal() {

			switchedIn();   // seated holding exactly the view-only link's mandate

			when(userRepository.findById(USER_ID)).thenReturn(Optional.of(homeUser()));
			when(participantService.get(COMPANY_ID))
					.thenReturn(Optional.of(participant(COMPANY_ID, "Beta Corp", true)));
			when(profileAccessService.findActiveAccess(USER_ID, COMPANY_ID))
					.thenReturn(Optional.of(viewOnlyLink()));

			assertThat(service.revalidateSession()).isEqualTo(SessionStatus.VALID);

			verify(userService, never()).buildPrincipal(any(), any(), any(), any());
			assertThat(currentPrincipal().getParticipantId()).isEqualTo(COMPANY_ID);
		}

		/**
		 * The no-privilege-bleed invariant, now on the REFRESH path. The link's mandate at Beta Corp was cut back
		 * (APPROVE_TRANSACTION taken away); the session must be rebuilt from the LINK's mandate ALONE. Rebuild it
		 * from the user's own row — or union the two — and a signatory at their own profile silently becomes a
		 * signatory at every profile they can merely look at.
		 */
		@Test
		void changedLinkMandateRefreshesFromTheLinkAloneAndNeverFromHome() {

			seatSwitchedSessionHolding(SystemPermission.ROLE_CLIENT,
					SystemPermission.ROLE_CLIENT_ACCOUNT_BALANCE,
					SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);

			when(userRepository.findById(USER_ID)).thenReturn(Optional.of(homeUser()));
			when(participantService.get(COMPANY_ID))
					.thenReturn(Optional.of(participant(COMPANY_ID, "Beta Corp", true)));
			// The link is still ACTIVE — only its mandate shrank: APPROVE_TRANSACTION has been taken off it.
			when(profileAccessService.findActiveAccess(USER_ID, COMPANY_ID))
					.thenReturn(Optional.of(linkGranting(SystemPermission.ROLE_CLIENT,
							SystemPermission.ROLE_CLIENT_ACCOUNT_BALANCE)));

			assertThat(service.revalidateSession()).isEqualTo(SessionStatus.MANDATE_REFRESHED);

			// Still standing in the linked profile — the access was not withdrawn, only trimmed.
			assertThat(currentPrincipal().getParticipantId()).isEqualTo(COMPANY_ID);
			assertThat(currentPrincipal().getHomeParticipantId()).isEqualTo(HOME_ID);

			assertThat(currentAuthorities()).containsExactlyInAnyOrder(
					SystemPermission.ROLE_CLIENT.name(),
					SystemPermission.ROLE_CLIENT_ACCOUNT_BALANCE.name());

			// The home mandate did NOT leak in on the way through: the user holds both of these at their own
			// profile, and neither may follow them into Beta Corp.
			assertThat(currentAuthorities()).doesNotContain(
					SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION.name(),
					SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION.name());
		}
	}

	@Nested
	@DisplayName("returnToHomeProfile()")
	class ReturnHome {

		@Test
		void rebuildsThePrincipalAtTheUsersOwnProfileWithTheirOwnMandate() {

			switchedIn();

			when(userRepository.findById(USER_ID)).thenReturn(Optional.of(homeUser()));
			when(participantService.get(HOME_ID)).thenReturn(Optional.of(participant(HOME_ID, "Acme Corp", true)));

			// Standing in Beta Corp on the link's view-only mandate before the eviction.
			assertThat(currentPrincipal().getParticipantId()).isEqualTo(COMPANY_ID);
			assertThat(currentAuthorities())
					.doesNotContain(SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION.name());

			service.returnToHomeProfile();

			AuthenticatedUser principal = currentPrincipal();
			assertThat(principal.getParticipantId()).isEqualTo(HOME_ID);
			assertThat(principal.getParticipantName()).isEqualTo("Acme Corp");
			assertThat(principal.getHomeParticipantId()).isEqualTo(HOME_ID);

			// The home mandate comes back in full — the session is theirs again, not a stripped one.
			assertThat(currentAuthorities()).containsExactlyInAnyOrder(
					SystemPermission.ROLE_CLIENT.name(),
					SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION.name(),
					SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION.name());

			// No link is consulted: home is the user's own row.
			verify(profileAccessService, never()).findActiveAccess(anyString(), anyString());
		}

		/** A session silently changing which profile it acts as must be explainable afterwards. */
		@Test
		void auditsTheReturnAsAProfileSwitch() {

			switchedIn();

			when(userRepository.findById(USER_ID)).thenReturn(Optional.of(homeUser()));
			when(participantService.get(HOME_ID)).thenReturn(Optional.of(participant(HOME_ID, "Acme Corp", true)));

			service.returnToHomeProfile();

			Map<String, Object> details = capturedSuccessDetails();
			assertThat(details).containsEntry("fromParticipantId", COMPANY_ID)
					.containsEntry("fromProfileName", "Beta Corp")
					.containsEntry("toParticipantId", HOME_ID)
					.containsEntry("toProfileName", "Acme Corp")
					.containsEntry("home", true);
		}

		@Test
		void deactivatedUserCannotBeReturnedHome() {

			switchedIn();

			User user = homeUser();
			user.setActive(false);
			when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));

			assertThatThrownBy(() -> service.returnToHomeProfile())
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("User is not active");

			// The session is not quietly handed the home mandate on the way out.
			verify(userService, never()).buildPrincipal(any(), any(), any(), any());
			assertThat(currentPrincipal().getParticipantId()).isEqualTo(COMPANY_ID);
		}
	}
}
