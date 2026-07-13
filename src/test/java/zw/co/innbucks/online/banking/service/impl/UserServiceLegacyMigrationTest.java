package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.enums.SeededRole;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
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
import zw.co.innbucks.online.banking.support.TestFixtures;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.HashSet;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The startup conversion from retired ROLE_BACK_OFFICE_* permission rows to
 * roles. Runs on every boot, so idempotency is part of the contract.
 */
@ExtendWith(MockitoExtension.class)
class UserServiceLegacyMigrationTest {

	private static final String USER_ID = "user-1";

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

	private final Role tellerRole  = Role.builder().name("Teller").systemRole(true).build();
	private final Role auditorRole = Role.builder().name("Auditor").systemRole(true).build();

	@BeforeEach
	void setUp() {

		service = new UserService(userRepository, permissionService, roleService, credentialService,
				credentialRepository, notificationService, participantService,
				resetTokenRepository, serviceConfig, bCryptPasswordEncoder, approvalTierRepository,
				groupRepository, auditEventPublisher);

		tellerRole.setId("role-teller");
		auditorRole.setId("role-auditor");
		lenient().when(roleService.getByName(SeededRole.TELLER.getDisplayName()))
				.thenReturn(Optional.of(tellerRole));
		lenient().when(roleService.getByName(SeededRole.AUDITOR.getDisplayName()))
				.thenReturn(Optional.of(auditorRole));
	}

	private User backOfficeUser(SystemPermission... legacyPermissions) {

		User user = TestFixtures.user();
		user.setId(USER_ID);
		user.setPermissions(new HashSet<>(TestFixtures.permissionSet(legacyPermissions)));
		user.setRoles(new HashSet<>());
		lenient().when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
		return user;
	}

	@Test
	void convertsLegacyBundleToSeededRoleAndRemovesRows() {

		User user = backOfficeUser(SystemPermission.ROLE_BACK_OFFICE, SystemPermission.ROLE_BACK_OFFICE_TELLER);

		service.migrateLegacyBackOfficePermissions(USER_ID);

		assertThat(user.getRoles()).containsExactly(tellerRole);
		assertThat(user.getPermissions()).isEmpty();
		verify(userRepository).saveAndFlush(user);
	}

	@Test
	void isANoOpForUsersWithoutLegacyRows() {

		User user = backOfficeUser(SystemPermission.ROLE_ADMIN);

		service.migrateLegacyBackOfficePermissions(USER_ID);

		assertThat(user.getPermissions()).hasSize(1);
		verify(userRepository, never()).saveAndFlush(any());
	}

	@Test
	void defaultsBareBaseUsersToAuditor() {

		User user = backOfficeUser(SystemPermission.ROLE_BACK_OFFICE);

		service.migrateLegacyBackOfficePermissions(USER_ID);

		assertThat(user.getRoles()).containsExactly(auditorRole);
		assertThat(user.getPermissions()).isEmpty();
	}

	@Test
	void keepsUnmappedAdminBundleForManualReassignment() {

		User user = backOfficeUser(SystemPermission.ROLE_BACK_OFFICE_ADMIN);

		service.migrateLegacyBackOfficePermissions(USER_ID);

		// row stays as evidence; user still gets the read-only floor
		assertThat(user.getPermissions())
				.extracting(p -> p.getName())
				.containsExactly(SystemPermission.ROLE_BACK_OFFICE_ADMIN);
		assertThat(user.getRoles()).containsExactly(auditorRole);
	}

	@Test
	void preservesClientPermissionRowsUntouched() {

		User user = backOfficeUser(SystemPermission.ROLE_BACK_OFFICE_TELLER, SystemPermission.ROLE_CLIENT);

		service.migrateLegacyBackOfficePermissions(USER_ID);

		assertThat(user.getPermissions())
				.extracting(p -> p.getName())
				.containsExactly(SystemPermission.ROLE_CLIENT);
		assertThat(user.getRoles()).containsExactly(tellerRole);
	}

	@Test
	void keepsExistingRolesWhenReRunOnPartiallyMigratedUser() {

		User user = backOfficeUser(SystemPermission.ROLE_BACK_OFFICE_TELLER);
		user.getRoles().add(auditorRole);

		service.migrateLegacyBackOfficePermissions(USER_ID);

		assertThat(user.getRoles()).containsExactlyInAnyOrder(tellerRole, auditorRole);
	}

	@Test
	void candidateQueryTargetsOnlyLegacyScopedValues() {

		when(userRepository.findDistinctByPermissions_NameIn(any())).thenReturn(java.util.List.of());

		service.findUsersHoldingLegacyBackOfficePermissions();

		verify(userRepository).findDistinctByPermissions_NameIn(org.mockito.ArgumentMatchers.argThat(names ->
				names.contains(SystemPermission.ROLE_BACK_OFFICE_TELLER)
						&& names.contains(SystemPermission.ROLE_BACK_OFFICE)
						&& !names.contains(SystemPermission.ROLE_ADMIN)
						&& !names.contains(SystemPermission.BATCH_VIEW)
						&& !names.contains(SystemPermission.ROLE_CLIENT)));
	}
}
