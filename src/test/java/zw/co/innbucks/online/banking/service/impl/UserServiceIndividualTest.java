package zw.co.innbucks.online.banking.service.impl;

import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.UpdateUserPermissionsDto;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.Credential;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.repository.ApprovalTierRepository;
import zw.co.innbucks.online.banking.repository.CredentialRepository;
import zw.co.innbucks.online.banking.repository.GroupRepository;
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

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The individual branch of user provisioning. assignUserRole had NO individual case before this feature:
 * an individual's user was created with zero authorities — not even ROLE_CLIENT — so nothing rendered
 * after they logged in. These tests pin the fixed permission set, the one-user cap, and the refusal to
 * edit an individual's permissions.
 */
@ExtendWith({MockitoExtension.class, MockSecurityContextExtension.class})
class UserServiceIndividualTest {

	private static final String INDIVIDUAL_ID = "individual-1";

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

		// permissionService resolves each SystemPermission to its row
		lenient().when(permissionService.getPermissionByName(any(SystemPermission.class)))
				.thenAnswer(i -> Optional.of(TestFixtures.permission(i.getArgument(0))));
	}

	private Participant individual() {
		Participant p = Participant.builder()
				.name("John Moyo")
				.participantType(ParticipantType.INDIVIDUAL)
				.authType(AuthType.SIMPLE)
				.active(true)
				.build();
		p.setId(INDIVIDUAL_ID);
		return p;
	}

	/**
	 * Built exactly as IndividualOnboardingServiceImpl builds it — and that means NO permission set.
	 * The field has no initializer, so a Lombok-built User carries a null one; only the DTO mapper the
	 * admin screens go through allocates it. Handing this fixture a `new HashSet<>()` is what let a live
	 * NullPointerException through a green test: the fixture set up a state the real caller never
	 * produces. Do not "helpfully" re-add it.
	 */
	private User newIndividualUser() {
		return User.builder()
				.firstName("John").lastName("Moyo")
				.email("john.moyo@example.com").msisdn("263771234567")
				.participantId(INDIVIDUAL_ID)
				.active(true)
				.userPermissions(Set.of())
				.credential(Credential.builder().username("john.moyo").active(true).build())
				.build();
	}

	@Test
	@SneakyThrows
	void anIndividualsUserGetsTheFixedRetailPermissionSet() {
		when(participantService.findByIdAndValidate(INDIVIDUAL_ID)).thenReturn(individual());
		when(participantService.isIndividual(INDIVIDUAL_ID)).thenReturn(true);
		when(userRepository.countAllByParticipantId(INDIVIDUAL_ID)).thenReturn(0L);
		when(userRepository.saveAndFlush(any(User.class))).thenAnswer(i -> {
			User u = i.getArgument(0);
			if (u.getId() == null) u.setId("user-1");
			return u;
		});

		User user = newIndividualUser();
		service.post(user);

		Set<SystemPermission> granted = user.getPermissions().stream()
				.map(Permission::getName)
				.collect(Collectors.toSet());

		// APPROVE_TRANSACTION is not optional: the individual is their own approver, and authorizeAction's
		// per-action check demands ROLE_CLIENT + ROLE_CLIENT_APPROVE_TRANSACTION even for the SIMPLE
		// self-approval that completes their own transfer. Without it every transfer would stall.
		assertThat(granted).containsExactlyInAnyOrderElementsOf(List.of(
				SystemPermission.ROLE_CLIENT,
				SystemPermission.ROLE_CLIENT_ACCOUNT_BALANCE,
				SystemPermission.ROLE_CLIENT_ACCOUNT_STATEMENT,
				SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION,
				SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION,
				SystemPermission.ROLE_CLIENT_VIEW_TRANSACTIONS));
	}

	@Test
	void aSecondUserForAnIndividualIsRejected() {
		when(participantService.isIndividual(INDIVIDUAL_ID)).thenReturn(true);
		when(userRepository.countAllByParticipantId(INDIVIDUAL_ID)).thenReturn(1L);

		// A second user would also be a second approver — quietly turning a self-approving retail
		// profile into an unintended maker-checker one.
		assertThatThrownBy(() -> service.post(newIndividualUser()))
				.isInstanceOf(ValidationException.class)
				.hasMessageContaining("only have one user");

		verify(userRepository, never()).saveAndFlush(any(User.class));
	}

	@Test
	void editingAnIndividualsPermissionsIsRejected() {
		when(participantService.isIndividual(INDIVIDUAL_ID)).thenReturn(true);
		when(userRepository.findFirstByParticipantIdAndId(INDIVIDUAL_ID, "user-1"))
				.thenReturn(Optional.of(newIndividualUser()));

		var request = new UpdateUserPermissionsDto();
		request.setPermissions(List.of("ACCOUNT_BALANCE"));

		// The picker is a corporate concept. Allowing an edit could strip APPROVE_TRANSACTION and leave
		// the person unable to complete their own transfers, with no second approver to fall back on.
		assertThatThrownBy(() -> service.updateUserPermissions(INDIVIDUAL_ID, "user-1", request))
				.isInstanceOf(ValidationException.class)
				.hasMessageContaining("fixed permission set");
	}

	@Test
	@SneakyThrows
	void corporateUserProvisioningIsUnaffected() {
		Participant corporate = Participant.builder()
				.name("ABC Holdings")
				.participantType(ParticipantType.CORPORATE)
				.authType(AuthType.BASIC)
				.active(true)
				.build();
		corporate.setId("corporate-1");

		when(participantService.findByIdAndValidate("corporate-1")).thenReturn(corporate);
		when(participantService.isIndividual("corporate-1")).thenReturn(false);
		when(userRepository.saveAndFlush(any(User.class))).thenAnswer(i -> {
			User u = i.getArgument(0);
			if (u.getId() == null) u.setId("user-2");
			return u;
		});

		User user = User.builder()
				.firstName("Jane").lastName("Doe").email("jane@abc.co.zw")
				.participantId("corporate-1")
				.active(true)
				.permissions(new HashSet<>())
				.userPermissions(Set.of("ACCOUNT_BALANCE"))
				.credential(Credential.builder().username("jane.doe").active(true).build())
				.build();

		service.post(user);

		Set<SystemPermission> granted = user.getPermissions().stream()
				.map(Permission::getName)
				.collect(Collectors.toSet());

		// still the picker's selection, plus the base role — no cap, no fixed set
		assertThat(granted).containsExactlyInAnyOrder(
				SystemPermission.ROLE_CLIENT,
				SystemPermission.ROLE_CLIENT_ACCOUNT_BALANCE);
	}
}
