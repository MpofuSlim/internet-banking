package zw.co.innbucks.online.banking.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.AsyncConfigurer;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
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
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.PermissionService;
import zw.co.innbucks.online.banking.service.RoleService;
import zw.co.innbucks.online.banking.service.impl.UserService;

import java.util.HashSet;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;


@Slf4j
@Configuration
@EnableDiscoveryClient
@RequiredArgsConstructor
@EnableAsync(proxyTargetClass = true)
@EnableFeignClients(value = ("zw.co.innbucks"))
@ComponentScan(basePackages = {"zw.co.innbucks"})
@EntityScan(basePackages = {"zw.co.innbucks.online.banking", "zw.co.innbucks.core.model.banking"})
public class AppConfig implements AsyncConfigurer {

	protected final UserService           userService;
	protected final PermissionService     permissionService;
	protected final RoleService           roleService;
	protected final ParticipantService    participantService;
	protected final ClientFeatureService  clientFeatureService;
	protected final BCryptPasswordEncoder bCryptPasswordEncoder;
	// Default-admin password now lives on ServiceConfig (service-config.defaultAdminPassword) — no
	// in-source default, so a missing value fails loud at seed time instead of using a public one.
	protected final ServiceConfig         serviceConfig;

	/**
	 * Default executor for every {@code @Async} method. Boot's auto-configured executor has an
	 * UNBOUNDED queue, so a burst of async work (e.g. confirmation emails / transaction saves) can pile
	 * up tasks until the heap is exhausted. This one caps the queue and falls back to CallerRunsPolicy:
	 * once the pool and queue are full the submitting thread runs the task itself, applying backpressure
	 * instead of growing memory without limit. The heavy batch / standing-order fan-outs keep their own
	 * dedicated fixed pools and are unaffected.
	 */
	@Override
	public Executor getAsyncExecutor() {
		ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
		executor.setCorePoolSize(4);
		executor.setMaxPoolSize(8);
		executor.setQueueCapacity(100);
		executor.setThreadNamePrefix("ob-async-");
		executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
		executor.initialize();
		return executor;
	}

	@Bean
	public CommandLineRunner seedInitialData() {

		return args -> {
			setUpPermissions();
			setUpRoles();
			setUpInitialParticipant();
			migrateLegacyBackOfficeUsers();
			// A feature with no row resolves to OFF, so this must run on every boot: it is what keeps a
			// newly-added feature (or a fresh database) from silently withdrawing a live corporate
			// capability. Existing cells are never overwritten — a back office toggle always wins.
			clientFeatureService.seedMissingCells();
			// One-time bridge for the SystemSetting feature flags now on the matrix — must run AFTER the
			// seed so the replacement cells exist before the orphaned UTILITY_PAYMENTS rows are removed.
			clientFeatureService.retireLegacyFeatureFlags();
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
			// Gate the whole one-time first-startup seed on the admin password being configured — the
			// property has no in-source default (see ServiceConfig.defaultAdminPassword). Check BEFORE
			// creating the participant: otherwise the participant would exist, this count would be > 0
			// on the next boot, and the admin (created only inside this block) would never be seeded.
			// Skipping both here means a restart with the key set re-runs the full seed.
			if (!StringUtils.hasText(serviceConfig.getDefaultAdminPassword())) {
				log.warn("service-config.defaultAdminPassword is not set — skipping initial back office "
						+ "participant + admin seeding. Set the key and restart to create them.");
				return;
			}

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

			// Password presence is already guaranteed by the guard in setUpInitialParticipant (this is
			// only reached during the gated first-startup seed).
			String encodedPassword = bCryptPasswordEncoder.encode(serviceConfig.getDefaultAdminPassword());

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

			// NEVER log the password — this is always-on INFO logging (unrelated to logClearToken).
			log.info("Creating default admin with username [{}]", credential.getUsername());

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
