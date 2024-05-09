package zw.co.innbucks.web.banking.service;

import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Async;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.web.server.ResponseStatusException;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.web.banking.domain.enums.SystemPermission;
import zw.co.innbucks.web.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.web.banking.domain.model.Credential;
import zw.co.innbucks.web.banking.domain.model.PasswordResetToken;
import zw.co.innbucks.web.banking.domain.model.Permission;
import zw.co.innbucks.web.banking.domain.model.User;
import zw.co.innbucks.web.banking.repository.PasswordResetTokenRepository;
import zw.co.innbucks.web.banking.repository.UserRepository;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static zw.co.innbucks.web.banking.util.ServiceUtils.getAuthorities;


@Slf4j
@Service
public class UserService extends AbstractJpaCrudService<User> implements UserDetailsService {

	final   PermissionService            permissionService;
	final   UserRepository               userRepository;
	final   CredentialService            credentialService;
	final   ParticipantService           participantService;
	final   NotificationService          notificationService;
	final   PasswordResetTokenRepository resetTokenRepository;
	@Value("${console.app.name:InnBucks Web Banking}")
	private String                       appName;
	@Value("${console.app.baseUrl:http://localhost:8070/}")
	private String                       appBaseUrl;
	@Value("${console.security.password.resetTokenExpiry:60}")
	private long                         passwordResetTokenExpiry;

	public UserService(UserRepository userRepository,
	                   PermissionService permissionService, @Lazy CredentialService credentialService,
	                   NotificationService notificationService,
	                   ParticipantService participantService,
	                   PasswordResetTokenRepository resetTokenRepository) {

		this.userRepository = userRepository;
		this.permissionService = permissionService;
		this.credentialService = credentialService;
		this.notificationService = notificationService;
		this.participantService = participantService;
		this.resetTokenRepository = resetTokenRepository;
	}

	public List<User> getClientUsers(String clientId) {

		return userRepository.findAllByParticipantId(clientId);
	}

	public User assignRoleToUser(String userId, String role) {

		Optional<User> optionalUser = get(userId);

		if (optionalUser.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND,
					String.format("Failed to locate requested resource with id: %s", userId));
		}

		User user = optionalUser.get();
		Optional<Permission> roleOptional = permissionService.getPermissionByName(SystemPermission.valueOf(role));

		if (roleOptional.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND,
					String.format("Failed to locate requested role: %s", role));
		}

		user.setPermissions(new HashSet<>());
		user.getPermissions().add(roleOptional.get());
		return put(user);

	}

	public Optional<User> getUserByEmail(String email) {

		return Optional.ofNullable(userRepository.findFirstByEmail(email));
	}

	public User unAssignRoleToUser(String userId, String role) {

		Optional<User> optionalUser = get(userId);

		if (optionalUser.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND,
					String.format("Failed to locate requested resource with id: %s", userId));
		}

		User user = optionalUser.get();
		user.setPermissions(new HashSet<>());

		return put(user);

	}

	@Override
	public User post(User user) {

		validateUser(user);
		assignUserRole(user);

		user = super.post(user);
		sendPasswordResetNotification(user);

		return user;
	}

	@SneakyThrows
	private void assignUserRole(User user) {

		var participant = participantService.findByIdAndValidate(user.getParticipantId());
		var permissions = new ArrayList<SystemPermission>();

		switch (participant.getParticipantType()) {
			case CORPORATE -> {
				permissions.add(SystemPermission.ROLE_CLIENT);
				user.getUserPermissions().forEach(userPermissions -> permissions.add(SystemPermission.valueOf(
						"ROLE_CLIENT_".concat(userPermissions))));
			}
			case BACK_OFFICE -> permissions.add(SystemPermission.ROLE_BACK_OFFICE);
		}

		if (!CollectionUtils.isEmpty(permissions)) {
			permissions.forEach(permission -> {
				var permissionOptional = permissionService.getPermissionByName(permission);
				permissionOptional.ifPresent(p -> user.getPermissions().add(p));
			});
		}
	}

	@SneakyThrows
	private void validateUser(User user) {

		User existingUser = userRepository.findFirstByEmail(user.getEmail());

		if (existingUser != null) {
			throw new ValidationException(String.format("User with email: %s already exists",
					existingUser.getEmail()));
		}

		credentialService.validateCredential(user.getCredential());

	}

	@Override
	public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {

		User user = userRepository.findFirstByCredential_Username(email);

		if (user == null) {
			throw new UsernameNotFoundException("Invalid user credentials");
		}

		var participantOptional = participantService.findById(user.getParticipantId());

		if (participantOptional.isEmpty()) {
			throw new UsernameNotFoundException("Invalid client");
		}

		Credential credential = user.getCredential();
		return AuthenticatedUser.builder()
				.id(user.getId())
				.created(user.getCreated())
				.participantId(user.getParticipantId())
				.participantName(participantOptional.get().getName())
				.firstName(user.getFirstName())
				.lastName(user.getLastName())
				.email(user.getEmail())
				.username(credential.getUsername())
				.password(credential.getPassword())
				.isEnabled(credential.isActive())
				.isAccountNonLocked(!credential.isLocked())
				.isCredentialsNonExpired(credential.isActive())
				.isAccountNonExpired(credential.isActive())
				.authorities(getAuthorities(user.getPermissions()))
				.build();
	}


	@Override
	public void delete(String id) {

		Optional<User> optionalUser = get(id);

		if (optionalUser.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND,
					String.format("Failed to locate requested resource with id: %s", id));
		}

		User user = optionalUser.get();
		user.setDeleted(LocalDateTime.now());

		if (!Objects.isNull(user.getCredential())) {
			user.getCredential().setDeleted(LocalDateTime.now());
		}

		super.post(user);
	}

	@Cacheable(value = "userCache", key = "#root.methodName")
	public long getNumberOfUsers() {

		return userRepository.count();
	}

	@Async
	public void sendPasswordResetNotification(User user) {

		PasswordResetToken passwordResetToken = PasswordResetToken.builder()
				.userId(user.getId())
				.token(UUID.randomUUID().toString())
				.expiryDate(LocalDateTime.now().plusMinutes(passwordResetTokenExpiry))
				.build();

		resetTokenRepository.saveAndFlush(passwordResetToken);

		StringBuilder messageBuilder = new StringBuilder(String.format("<h4>Hi %s,</h4>", user.getFirstName()));
		messageBuilder.append(String.format("Welcome to %s!<br/><br/>", appName));
		messageBuilder.append("Please use the details below to access the platform: <br/><br/>");
		messageBuilder.append(String.format("Username: %s <br/><br/>", user.getCredential().getUsername()));
		messageBuilder.append("Click the link below to reset your password: <br/>");
		messageBuilder.append(String.format("%s%s%s", appBaseUrl, "auth/change-password/",
				passwordResetToken.getToken()));
		String subject = String.format("Welcome to %s", appName);
		notificationService.sendEmail(user.getEmail(), subject, messageBuilder.toString(), true);
	}

	public User changeUserPassword(String userId, String password) throws ValidationException {

		Optional<User> optionalUser = get(userId);

		if (optionalUser.isEmpty()) {
			throw new ValidationException(String.format("Failed to locate user with id: %s", userId));
		}

		User user = optionalUser.get();
		Credential credential = user.getCredential();

		if (Objects.isNull(credential)) {
			throw new ValidationException(String.format("Failed to locate user with id: %s", userId));
		}

		credential.setLoginAttempts(0);
		credential.setLocked(false);
		credential.setActive(true);
		credential.setPassword(password);

		return userRepository.saveAndFlush(user);

	}

	public List<User> getUsers() {

		return userRepository.findAll();
	}

	@Override
	public JpaCrudRepository<User> getRepository() {

		return userRepository;
	}
}
