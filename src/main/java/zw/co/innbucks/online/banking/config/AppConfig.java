package zw.co.innbucks.online.banking.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.enums.SeededRole;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.Credential;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.domain.model.Role;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.PermissionService;
import zw.co.innbucks.online.banking.service.RoleService;
import zw.co.innbucks.online.banking.service.impl.UserService;

import java.util.HashSet;
import java.util.Optional;


@Slf4j
@Configuration
@EnableDiscoveryClient
@RequiredArgsConstructor
@EnableAsync(proxyTargetClass = true)
@EnableFeignClients(value = ("zw.co.innbucks"))
@ComponentScan(basePackages = {"zw.co.innbucks"})
@EntityScan(basePackages = {"zw.co.innbucks.online.banking", "zw.co.innbucks.core.model.banking"})
public class AppConfig {

	protected final UserService           userService;
	protected final PermissionService     permissionService;
	protected final RoleService           roleService;
	protected final ParticipantService    participantService;
	protected final BCryptPasswordEncoder bCryptPasswordEncoder;
	@Value("${app.secuirity.defaultAdminPassword:admin16208P@sswOrD}")
	private         String                defaultPassword;

	@Bean
	public CommandLineRunner seedInitialData() {

		return args -> {
			setUpPermissions();
			setUpRoles();
			setUpInitialParticipant();
			migrateLegacyBackOfficeUsers();
		};
	}

	/**
	 * Converts users still on retired ROLE_BACK_OFFICE_* permission rows to the
	 * seeded roles, one transaction per user so a single bad record cannot roll
	 * back the rest. Runs every boot; users with no legacy rows are untouched.
	 */
	private void migrateLegacyBackOfficeUsers() {

		var candidates = userService.findUsersHoldingLegacyBackOfficePermissions();
		if (candidates.isEmpty()) {
			return;
		}

		log.info("Migrating {} back office user(s) from retired role bundles to roles", candidates.size());
		for (User user : candidates) {
			try {
				userService.migrateLegacyBackOfficePermissions(user.getId());
			} catch (Exception e) {
				log.error("Failed to migrate user {} — continuing with remaining users", user.getId(), e);
			}
		}
	}

	/**
	 * Inserts each seeded role once (matched by name) and never overwrites —
	 * ops may edit a seeded role's permission set at runtime and the edit must
	 * survive restarts. Runs after setUpPermissions so every permission row
	 * the roles reference already exists.
	 */
	private void setUpRoles() {

		for (SeededRole seededRole : SeededRole.values()) {
			var permissions = new HashSet<Permission>();
			seededRole.getPermissions().forEach(systemPermission ->
					permissionService.getPermissionByName(systemPermission).ifPresent(permissions::add));

			var role = Role.builder()
					.name(seededRole.getDisplayName())
					.description(seededRole.getDescription())
					.systemRole(true)
					.permissions(permissions)
					.build();
			roleService.postIfNotFound(role);
		}
	}

	private void setUpInitialParticipant() {

		long countParticipantsByType = participantService.countParticipantsByType(ParticipantType.BACK_OFFICE);

		if (countParticipantsByType <= 0) {
			log.info("Creating initial back office participant");

			Participant participant = Participant.builder()
					.participantType(ParticipantType.BACK_OFFICE)
					.authType(AuthType.BASIC)
					.active(true)
					.email("info@innbucks.co.zw")
					.name("InnBucks Back Office")
					.build();
			participant = participantService.post(participant);

			setUpInitialAdmin(participant.getId());
		}

	}

	private void setUpInitialAdmin(String participantId) {

		//check if there is an admin
		Optional<Permission> roleOptional = permissionService.getPermissionByName(SystemPermission.ROLE_ADMIN);

		if (roleOptional.isPresent()) {
			Permission adminRole = roleOptional.get();

			log.info(String.format("Creating initial admin user, for participantId %s", participantId));

			HashSet<Permission> permissions = new HashSet<>();
			permissions.add(adminRole);

			String encodedPassword = bCryptPasswordEncoder.encode(defaultPassword);

			Credential credential = Credential.builder()
					.username("admin.OnlineBanking")
					.password(encodedPassword)
					.locked(false)
					.active(true)
					.build();

			User user = User.builder()
					.participantId(participantId)
					.firstName("Super")
					.lastName("Admin")
					.active(true)
					.email("banking.innbucks.co.zw")
					.permissions(permissions)
					.credential(credential)
					.build();

			log.info(String.format("Creating default admin with details: username: %s and password:%s",
					credential.getUsername(), defaultPassword));

			userService.post(user);
		}
	}

	private void setUpPermissions() {

		for (SystemPermission systemPermission : SystemPermission.values()) {
			var permission = Permission.builder()
					.name(systemPermission)
					.description(systemPermission.getDescription())
					.build();
			permissionService.postIfNotFound(permission);
		}
	}
}
