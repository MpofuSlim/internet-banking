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
import zw.co.innbucks.online.banking.repository.UserRepository;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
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
	@Mock private SystemSettingService       systemSettingService;
	@Mock private AuditEventPublisher        auditEventPublisher;

	private ProfileSwitchServiceImpl service;

	@BeforeEach
	void setUp() {

		MockSecurityContext.setDefaultUser();   // participantId = HOME_ID, authorities include INITIATE_TRANSACTION

		service = new ProfileSwitchServiceImpl(userRepository, participantService, profileAccessService, userService,
				systemSettingService, auditEventPublisher);

		lenient().when(systemSettingService.isFeatureEnabled(SystemSettingService.MULTI_PROFILE_ACCESS_ENABLED_KEY))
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

			when(systemSettingService.isFeatureEnabled(SystemSettingService.MULTI_PROFILE_ACCESS_ENABLED_KEY))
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
}
