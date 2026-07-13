package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.UpdateUserDetailsDto;
import zw.co.innbucks.online.banking.domain.model.ApprovalTier;
import zw.co.innbucks.online.banking.domain.model.Credential;
import zw.co.innbucks.online.banking.domain.model.Role;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.repository.ApprovalTierRepository;
import zw.co.innbucks.online.banking.repository.GroupRepository;
import zw.co.innbucks.online.banking.repository.CredentialRepository;
import zw.co.innbucks.online.banking.repository.PasswordResetTokenRepository;
import zw.co.innbucks.online.banking.repository.UserRepository;
import zw.co.innbucks.online.banking.service.CredentialService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.PermissionService;
import zw.co.innbucks.online.banking.service.RoleService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.MockSecurityContextExtension;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith({MockitoExtension.class, MockSecurityContextExtension.class})
class UserServiceTest {

	@Mock private UserRepository userRepository;
	@Mock private PermissionService permissionService;
	@Mock private RoleService roleService;
	@Mock private CredentialService credentialService;
	@Mock private CredentialRepository credentialRepository;
	@Mock private NotificationService notificationService;
	@Mock private ParticipantService participantService;
	@Mock private PasswordResetTokenRepository resetTokenRepository;
	@Mock private ServiceConfig serviceConfig;
	@Mock private BCryptPasswordEncoder bCryptPasswordEncoder;
	@Mock private ApprovalTierRepository approvalTierRepository;
	@Mock private GroupRepository groupRepository;
	@Mock private AuditEventPublisher auditEventPublisher;

	private UserService service;

	@BeforeEach
	void setUp() {
		service = new UserService(userRepository, permissionService, roleService, credentialService,
				credentialRepository, notificationService, participantService,
				resetTokenRepository, serviceConfig, bCryptPasswordEncoder, approvalTierRepository,
				groupRepository, auditEventPublisher);
		MockSecurityContext.setDefaultUser();
	}

	private static User member(String id) {
		User u = User.builder().firstName("First").lastName(id).build();
		u.setId(id);
		return u;
	}

	private static ApprovalTier tier(String name, int level, int requiredApprovals, User... members) {
		ApprovalTier t = ApprovalTier.builder()
				.participantId(TestFixtures.PARTICIPANT_ID)
				.name(name).tierLevel(level).requiredApprovals(requiredApprovals)
				.build();
		t.setMembers(new LinkedHashSet<>(List.of(members)));
		return t;
	}

	@Nested
	@DisplayName("deleteUser() — approval-authority guard")
	class DeleteUserTierGuard {

		// REGRESSION: deleting an approver could leave a level's quorum unsatisfiable —
		// every action routed there stalled forever, with only a log warning as a signal.
		// Pools are cumulative: removing a level-2 user shrinks level 1's pool too.
		@Test
		void deletingAMemberWhoseRemovalBreaksAQuorumIsBlocked() {
			User target = member("member-1");
			when(userRepository.findFirstByParticipantIdAndId(TestFixtures.PARTICIPANT_ID, "member-1"))
					.thenReturn(Optional.of(target));
			// Level 2 needs 2 approvals; pool at >=2 is exactly {member-1, member-2}.
			when(approvalTierRepository.findAllByParticipantIdOrderByTierLevelAsc(TestFixtures.PARTICIPANT_ID))
					.thenReturn(List.of(
							tier("Operations", 1, 1, member("junior")),
							tier("Executive", 2, 2, target, member("member-2"))));

			// ValidationException, not ResponseStatusException: its message travels as a
			// plain-text body the delete toaster shows; a status-only error gets swallowed
			// by the error dispatch and the back office never sees the explanation.
			assertThatThrownBy(() -> service.deleteUser(TestFixtures.PARTICIPANT_ID, "member-1"))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Update the approval levels");

			verify(userRepository, never()).saveAndFlush(any(User.class));
			assertThat(target.getDeleted()).isNull();
		}

		@Test
		void deletingAMemberWithQuorumsStillCoveredSucceeds() {
			User target = member("member-1");
			when(userRepository.findFirstByParticipantIdAndId(TestFixtures.PARTICIPANT_ID, "member-1"))
					.thenReturn(Optional.of(target));
			when(approvalTierRepository.findAllByParticipantIdOrderByTierLevelAsc(TestFixtures.PARTICIPANT_ID))
					.thenReturn(List.of(
							tier("Operations", 1, 1, member("junior")),
							tier("Executive", 2, 2, target, member("member-2"), member("member-3"))));
			when(userRepository.saveAndFlush(any(User.class))).thenAnswer(i -> i.getArgument(0));

			service.deleteUser(TestFixtures.PARTICIPANT_ID, "member-1");

			assertThat(target.getDeleted()).isNotNull();
		}

		@Test
		void deletingANonApproverIsUnaffected() {
			User target = member("member-1");
			when(userRepository.findFirstByParticipantIdAndId(TestFixtures.PARTICIPANT_ID, "member-1"))
					.thenReturn(Optional.of(target));
			when(approvalTierRepository.findAllByParticipantIdOrderByTierLevelAsc(TestFixtures.PARTICIPANT_ID))
					.thenReturn(List.of(tier("Operations", 1, 1, member("someone-else"))));
			when(userRepository.saveAndFlush(any(User.class))).thenAnswer(i -> i.getArgument(0));

			service.deleteUser(TestFixtures.PARTICIPANT_ID, "member-1");

			assertThat(target.getDeleted()).isNotNull();
		}
	}

	@Nested
	@DisplayName("updateUserDetails() — username is optional on update")
	class UpdateUserDetails {

		private User userWithUsername(String username) {
			Credential cred = Credential.builder().username(username).active(true).build();
			cred.setId("cred-1");
			User u = TestFixtures.user();
			u.setCredential(cred);
			return u;
		}

		private UpdateUserDetailsDto baseRequest() {
			UpdateUserDetailsDto req = new UpdateUserDetailsDto();
			req.setFirstName("John");
			req.setLastName("Smith");
			req.setEmail("john.smith@example.com");
			req.setMsisdn("0771234567");
			return req;
		}

		// REGRESSION: the admin user page omits the immutable username from the payload. A null
		// username must be treated as "leave unchanged", never run through the uniqueness check —
		// otherwise an autofilled/absent value collides with another user and the save is rejected.
		@Test
		void omittedUsernameLeavesItUnchangedAndSkipsUniquenessCheck() {
			User user = userWithUsername("jsmith");
			when(userRepository.findFirstByParticipantIdAndId(TestFixtures.PARTICIPANT_ID, TestFixtures.USER_ID))
					.thenReturn(Optional.of(user));
			when(userRepository.saveAndFlush(any(User.class))).thenAnswer(i -> i.getArgument(0));

			UpdateUserDetailsDto req = baseRequest();
			req.setLastName("Changed");   // a real change so it does not hit "No changes detected"
			req.setUsername(null);        // admin page never sends it

			User saved = service.updateUserDetails(TestFixtures.PARTICIPANT_ID, TestFixtures.USER_ID, req);

			assertThat(saved.getCredential().getUsername()).isEqualTo("jsmith");
			verify(credentialRepository, never()).findFirstByUsernameIgnoreCase(any());
		}

		// Uniqueness is case-insensitive: "TAKEN" must collide with an existing "taken".
		@Test
		void changingUsernameToAnotherUsersValueIsRejectedRegardlessOfCase() {
			User user = userWithUsername("jsmith");
			when(userRepository.findFirstByParticipantIdAndId(TestFixtures.PARTICIPANT_ID, TestFixtures.USER_ID))
					.thenReturn(Optional.of(user));
			Credential other = Credential.builder().username("taken").active(true).build();
			other.setId("cred-2");
			when(credentialRepository.findFirstByUsernameIgnoreCase("TAKEN")).thenReturn(other);

			UpdateUserDetailsDto req = baseRequest();
			req.setUsername("TAKEN");

			assertThatThrownBy(() ->
					service.updateUserDetails(TestFixtures.PARTICIPANT_ID, TestFixtures.USER_ID, req))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Username already exists");

			verify(userRepository, never()).saveAndFlush(any(User.class));
		}
	}

	@Nested
	class UpdateRoles {

		@Test
		void replacesRoleSetForParticipantUser() {
			User user = member("user-1");
			user.setRoles(new java.util.HashSet<>());
			Role teller = Role.builder().name("Teller").build();
			teller.setId("role-t");

			when(userRepository.findFirstByParticipantIdAndId(TestFixtures.PARTICIPANT_ID, "user-1"))
					.thenReturn(java.util.Optional.of(user));
			when(roleService.get("role-t")).thenReturn(java.util.Optional.of(teller));
			when(userRepository.saveAndFlush(any(User.class))).thenAnswer(i -> i.getArgument(0));

			User updated = service.updateUserRoles(TestFixtures.PARTICIPANT_ID, "user-1",
					java.util.List.of("role-t"));

			assertThat(updated.getRoles()).containsExactly(teller);
		}

		@Test
		void rejectsUnknownRoleId() {
			User user = member("user-1");
			when(userRepository.findFirstByParticipantIdAndId(TestFixtures.PARTICIPANT_ID, "user-1"))
					.thenReturn(java.util.Optional.of(user));
			when(roleService.get("ghost")).thenReturn(java.util.Optional.empty());

			assertThatThrownBy(() -> service.updateUserRoles(TestFixtures.PARTICIPANT_ID, "user-1",
					java.util.List.of("ghost")))
					.isInstanceOf(zw.co.innbucks.core.exception.ValidationException.class)
					.hasMessageContaining("Unknown role");
			verify(userRepository, never()).saveAndFlush(any());
		}

		@Test
		void rejectsUserOutsideParticipant() {
			when(userRepository.findFirstByParticipantIdAndId(TestFixtures.PARTICIPANT_ID, "foreign-user"))
					.thenReturn(java.util.Optional.empty());

			assertThatThrownBy(() -> service.updateUserRoles(TestFixtures.PARTICIPANT_ID, "foreign-user",
					java.util.List.of("role-t")))
					.isInstanceOf(zw.co.innbucks.core.exception.ValidationException.class)
					.hasMessageContaining("User not found");
		}
	}

	@Nested
	class ChangePassword {

		@Test
		void encodesTheRawPasswordRatherThanStoringItVerbatim() throws Exception {
			User user = member("user-1");
			var credential = zw.co.innbucks.online.banking.domain.model.Credential.builder()
					.username("u").password("old-hash").build();
			user.setCredential(credential);
			when(userRepository.findById("user-1")).thenReturn(java.util.Optional.of(user));
			when(bCryptPasswordEncoder.encode("raw-secret")).thenReturn("ENCODED");
			when(userRepository.saveAndFlush(any(User.class))).thenAnswer(i -> i.getArgument(0));

			service.changeUserPassword("user-1", "raw-secret");

			// The caller passes RAW; the service must BCrypt it, never persist the raw string.
			verify(bCryptPasswordEncoder).encode("raw-secret");
			assertThat(credential.getPassword()).isEqualTo("ENCODED");
		}
	}
}
