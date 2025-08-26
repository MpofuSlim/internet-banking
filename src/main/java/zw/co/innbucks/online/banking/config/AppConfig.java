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
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.Credential;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.PermissionService;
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
	protected final ParticipantService    participantService;
	protected final BCryptPasswordEncoder bCryptPasswordEncoder;
	@Value("${app.secuirity.defaultAdminPassword:admin16208P@sswOrD}")
	private         String                defaultPassword;

	@Bean
	public CommandLineRunner seedInitialData() {

		return args -> {
			setUpPermissions();
			setUpInitialParticipant();
		};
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
