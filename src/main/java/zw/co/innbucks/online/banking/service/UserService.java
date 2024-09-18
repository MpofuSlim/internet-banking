package zw.co.innbucks.online.banking.service;

import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Async;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.web.server.ResponseStatusException;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.online.banking.domain.model.Credential;
import zw.co.innbucks.online.banking.domain.model.PasswordResetToken;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.repository.PasswordResetTokenRepository;
import zw.co.innbucks.online.banking.repository.UserRepository;
import zw.co.innbucks.online.banking.util.ServiceUtils;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static zw.co.innbucks.online.banking.util.ServiceUtils.getAuthorities;


@Slf4j
@Service
public class UserService extends AbstractJpaCrudService<User> implements UserDetailsService {

	final PermissionService            permissionService;
	final UserRepository               userRepository;
	final CredentialService            credentialService;
	final ParticipantService           participantService;
	final NotificationService          notificationService;
	final PasswordResetTokenRepository resetTokenRepository;
	final ServiceConfig                serviceConfig;

	public UserService(UserRepository userRepository,
	                   PermissionService permissionService, @Lazy CredentialService credentialService,
	                   NotificationService notificationService,
	                   ParticipantService participantService,
	                   PasswordResetTokenRepository resetTokenRepository, ServiceConfig serviceConfig) {

		this.userRepository = userRepository;
		this.permissionService = permissionService;
		this.credentialService = credentialService;
		this.notificationService = notificationService;
		this.participantService = participantService;
		this.resetTokenRepository = resetTokenRepository;
		this.serviceConfig = serviceConfig;
	}

	public void acceptTerms(String clientId, String userId) {

		var userOptional = userRepository.findFirstByParticipantIdAndId(clientId, userId);

		if (userOptional.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND,
					String.format("Failed to locate requested role: %s", userId));
		}

		var user = userOptional.get();

		user.setTermsAccepted(true);
		user.setTermsAcceptedDate(LocalDateTime.now());
		user = this.put(user);

		var authentication = SecurityContextHolder.getContext().getAuthentication();
		var currentUser = WebUtil.getCurrentUser();

		if (!Objects.isNull(currentUser)) {
			currentUser.setTermsAccepted(user.isTermsAccepted());
			currentUser.setTermsAcceptedDate(user.getTermsAcceptedDate());

			var newAuth = new UsernamePasswordAuthenticationToken(
					currentUser,
					authentication.getCredentials(),
					authentication.getAuthorities()
			);

			SecurityContextHolder.getContext().setAuthentication(newAuth);
		}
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

	public Optional<User> getUserById(String userId) {

		return userRepository.findById(userId);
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
		
		user.setTwoFactorAuthEnabled(serviceConfig.isTwoFactorAuthEnabled());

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

		var participantOptional = participantService.get(user.getParticipantId());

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
				.isTermsAccepted(user.isTermsAccepted())
				.termsAcceptedDate(user.getTermsAcceptedDate())
				.isTwoFactorAuthEnabled(user.isTwoFactorAuthEnabled())
				.isAccountNonExpired(user.isActive())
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
				.token(ServiceUtils.generateToken())
				.expiryDate(LocalDateTime.now().plusMinutes(serviceConfig.getPasswordResetTokenExpiry()))
				.build();

		resetTokenRepository.saveAndFlush(passwordResetToken);

		StringBuilder messageBuilder = new StringBuilder(String.format("Dear %s,<br/><br/>", user.getFirstName()));
		messageBuilder.append("We are pleased to provide you with access to our online banking platform.<br/><br/>");
		messageBuilder.append(String.format("Your username is: <b>%s</b> <br/><br/>",
				user.getCredential().getUsername()));
		messageBuilder.append("Please click the link below to reset your password and access your account: <br/>");
		messageBuilder.append(String.format("<a href='%s%s%s'>Reset Your Password</a> - it expires after 60 " +
						"minutes.<br/><br/>",
				serviceConfig.getAppBaseUrl(),
				"auth/change-password/", passwordResetToken.getToken()));
		messageBuilder.append("For any assistance, contact us at support@innbucks.co.zw <br/><br/>");
		messageBuilder.append("Thank you for choosing InnBucks.");

		String subject = String.format("Welcome to %s", serviceConfig.getAppName());
		notificationService.sendEmail(new String[]{user.getEmail()}, subject, messageBuilder.toString(), true);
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
