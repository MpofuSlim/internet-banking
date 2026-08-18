package zw.co.innbucks.online.banking.service.impl;

import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Async;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;
import org.springframework.web.server.ResponseStatusException;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.core.util.Util;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.UpdateUserDetailsDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateUserPermissionsDto;
import zw.co.innbucks.online.banking.domain.dto.UserRoleMatrix;
import zw.co.innbucks.online.banking.audit.AuditDiffUtil;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.dto.StatusUpdateDto;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.enums.PermissionScope;
import zw.co.innbucks.online.banking.domain.enums.SeededRole;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.enums.TokenDeliveryChannel;
import zw.co.innbucks.online.banking.domain.enums.Status;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.PasswordResetToken;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.domain.model.Role;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.domain.model.ApprovalTier;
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
import zw.co.innbucks.online.banking.util.ServiceUtils;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static zw.co.innbucks.online.banking.util.ServiceUtils.getAuthorities;


@Slf4j
@Service
public class UserService extends AbstractJpaCrudService<User> implements UserDetailsService {

	final PermissionService            permissionService;
	final RoleService                  roleService;
	final UserRepository               userRepository;
	final CredentialService            credentialService;
	final CredentialRepository         credentialRepository;
	final ParticipantService           participantService;
	final NotificationService          notificationService;
	final PasswordResetTokenRepository resetTokenRepository;
	final ServiceConfig                serviceConfig;
	final BCryptPasswordEncoder        bCryptPasswordEncoder;
	final ApprovalTierRepository       approvalTierRepository;
	final GroupRepository              groupRepository;
	final AuditEventPublisher          auditEventPublisher;

	private static final String AUDIT_RESOURCE_TYPE = "User";

	// Pre-computed BCrypt hash for timing normalization (prevents username enumeration)
	// Uses strength 12 to match SecurityConfig.bCryptPasswordEncoder()
	private static final String DUMMY_PASSWORD_HASH = "$2a$12$LQv3c1yqBWVHxkd0LHAkCOYz6TtxMQJqhN8/X4.G" +
			"gHgHqGQ2e6Oy";

	public UserService(UserRepository userRepository,
	                   PermissionService permissionService, RoleService roleService,
	                   @Lazy CredentialService credentialService,
	                   CredentialRepository credentialRepository,
	                   NotificationService notificationService,
	                   ParticipantService participantService,
	                   PasswordResetTokenRepository resetTokenRepository, ServiceConfig serviceConfig,
	                   @Lazy BCryptPasswordEncoder bCryptPasswordEncoder,
	                   ApprovalTierRepository approvalTierRepository,
	                   GroupRepository groupRepository,
	                   AuditEventPublisher auditEventPublisher) {

		this.userRepository = userRepository;
		this.permissionService = permissionService;
		this.roleService = roleService;
		this.credentialService = credentialService;
		this.credentialRepository = credentialRepository;
		this.notificationService = notificationService;
		this.participantService = participantService;
		this.resetTokenRepository = resetTokenRepository;
		this.serviceConfig = serviceConfig;
		this.bCryptPasswordEncoder = bCryptPasswordEncoder;
		this.approvalTierRepository = approvalTierRepository;
		this.groupRepository = groupRepository;
		this.auditEventPublisher = auditEventPublisher;
	}

	public void acceptTerms(String clientId, String userId) {

		var userOptional = userRepository.findFirstByParticipantIdAndId(clientId, userId);

		if (userOptional.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND,
					String.format("Failed to locate requested user: %s", userId));
		}

		var user = userOptional.get();

		user.setTermsAccepted(true);
		user.setTermsAcceptedDate(LocalDateTime.now());
		user = this.put(user);

		// The date is on the user row, but a row only ever shows the LAST acceptance. The trail is what
		// can still say who accepted which terms, and when, after the row has moved on.
		auditEventPublisher.publishSuccess(AuditAction.TERMS_ACCEPTED, AUDIT_RESOURCE_TYPE, userId, null);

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

	@Transactional(readOnly = true)
	public List<User> getClientUsers(String clientId) {

		return userRepository.findAllByParticipantId(clientId);
	}

	/** Batch-fetches users by id in a single query — lets callers avoid an N+1 of {@link #get} per id. */
	@Transactional(readOnly = true)
	public List<User> getByIds(Collection<String> ids) {

		return userRepository.findAllById(ids);
	}

	/**
	 * Everyone who can act at this profile — its own users PLUS anyone holding active profile access to it.
	 *
	 * This backs the back office "users of this client" list AND the approval-tier member picker, so it must
	 * be the truthful set: a linked approver who cannot be seen here cannot be made a tier member, and at a
	 * TIERED client tier membership is what makes an approval eligible. They would be notified and then
	 * refused.
	 */
	@Transactional(readOnly = true)
	public Page<User> getClientUsersPaged(String clientId, Pageable pageable) {

		return userRepository.findProfileMembers(clientId, pageable);
	}

	@Transactional(readOnly = true)
	public Page<User> searchClientUsers(String clientId, String search, Pageable pageable) {

		return userRepository.searchProfileMembers(clientId, ServiceUtils.escapeLikeWildcards(search), pageable);
	}

	/**
	 * One user, IF they can act at this profile — natively or through active profile access. Approval-tier
	 * membership resolves through this, so a linked approver can be given an authority level.
	 */
	@Transactional(readOnly = true)
	public Optional<User> getProfileMember(String clientId, String userId) {

		return userRepository.findProfileMember(clientId, userId);
	}

	@Transactional(readOnly = true)
	public List<User> getClientUsersByPermission(String clientId, SystemPermission permission) {

		return userRepository.findUsersByParticipantIdAndPermission(clientId, permission);
	}

	/**
	 * Approvers holding {@code permission}, scoped to {@code groupId}'s department plus
	 * department-less cross-department staff. Use for back office approval notifications so the
	 * recipient set matches who may actually approve under department segregation.
	 */
	@Transactional(readOnly = true)
	public List<User> getClientUsersByPermissionAndGroup(String clientId, SystemPermission permission,
	                                                     String groupId) {

		return userRepository.findUsersByParticipantIdAndPermissionAndGroupId(clientId, permission, groupId);
	}

	// Counts everyone who can act at the profile, not merely its own users — the number beside a corporate
	// answers "how many people can move this client's money", and a linked signatory is one of them.
	@Transactional(readOnly = true)
	public long getNumberOfUsers(String client) {

		return userRepository.countProfileMembers(client);
	}

	public User assignRoleToUser(String userId, String role) {

		var optionalUser = get(userId);

		if (optionalUser.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND,
					String.format("Failed to locate requested resource with id: %s", userId));
		}

		var user = optionalUser.get();
		Optional<Permission> roleOptional = permissionService.getPermissionByName(SystemPermission.valueOf(role));

		if (roleOptional.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND,
					String.format("Failed to locate requested role: %s", role));
		}

		user.setPermissions(new HashSet<>());
		user.getPermissions().add(roleOptional.get());
		return put(user);

	}

	@Transactional(readOnly = true)
	public Optional<User> getUserByEmail(String email) {

		return Optional.ofNullable(userRepository.findFirstByEmail(email));
	}

	@Transactional(readOnly = true)
	public Optional<User> getUserByUsername(String username) {

		return Optional.ofNullable(userRepository.findFirstByCredential_Username(username));
	}

	// Lets the create form flag a taken username inline, before submit. Delegates to the credential
	// rule so availability and the create-time uniqueness check can never diverge.
	@Transactional(readOnly = true)
	public boolean isUsernameAvailable(String username) {

		return !credentialService.isUsernameTaken(username);
	}

	@Transactional(readOnly = true)
	public Optional<User> getClientUser(String clientId, String userId) {

		return userRepository.findFirstByParticipantIdAndId(clientId, userId);
	}

	public void changeUserPassword(String userId, String rawPassword) throws ValidationException {

		var optionalUser = get(userId);

		if (optionalUser.isEmpty()) {
			throw new ValidationException(String.format("Failed to locate user with id: %s", userId));
		}

		var user = optionalUser.get();
		var credential = user.getCredential();

		if (Objects.isNull(credential)) {
			throw new ValidationException(String.format("Failed to locate user with id: %s", userId));
		}

		credential.setLoginAttempts(0);
		credential.setLocked(false);
		credential.setActive(true);
		// Encode here so the caller passes a RAW password — storing a caller-supplied string verbatim
		// would persist cleartext the moment any caller forgot to pre-encode.
		credential.setPassword(bCryptPasswordEncoder.encode(rawPassword));
		userRepository.saveAndFlush(user);

		// This is the reset-link path (AuthApiController → SecurityService.changePassword): the user is
		// NOT signed in, so the record has to name them explicitly — there is no security context.
		var event = AuditEvent.builder()
				.action(AuditAction.PASSWORD_RESET_COMPLETED)
				.result(AuditResult.SUCCESS)
				.userId(user.getId())
				.username(credential.getUsername())
				.participantId(user.getParticipantId())
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(user.getId())
				.build();
		auditEventPublisher.publish(event);
	}

	/**
	 * Changes password for authenticated user.
	 * Precondition: User must be logged in (has valid session).
	 * Does NOT reset locked/active flags - user must already be authenticated.
	 *
	 * @param userId          The authenticated user's ID
	 * @param currentPassword Raw current password for verification
	 * @param newPassword     Raw new password to set
	 * @throws ValidationException if current password is incorrect or new password invalid
	 */
	public void changePasswordForAuthenticatedUser(String userId, String currentPassword, String newPassword)
			throws ValidationException {

		var optionalUser = get(userId);

		if (optionalUser.isEmpty()) {
			log.warn("Password change attempted for non-existent user: {}", userId);
			throw new ValidationException("Unable to change password. Please verify your current password.");
		}

		var user = optionalUser.get();
		var credential = user.getCredential();

		if (Objects.isNull(credential)) {
			log.warn("Password change attempted for user without credential: {}", userId);
			throw new ValidationException("Unable to change password. Please verify your current password.");
		}

		// Verify current password
		if (!bCryptPasswordEncoder.matches(currentPassword, credential.getPassword())) {
			log.info("Password change failed - incorrect current password for user: {} ({})",
					user.getEmail(), user.getParticipantId());

			// Worth a record of its own: repeated failures here are someone working on a session they
			// have already got hold of, which no LOGIN_FAILED would ever show.
			auditEventPublisher.publishFailure(AuditAction.PASSWORD_CHANGED,
					"Incorrect current password", null);

			throw new ValidationException("Unable to change password. Please verify your current password.");
		}

		// Verify new password is different from current
		if (bCryptPasswordEncoder.matches(newPassword, credential.getPassword())) {
			throw new ValidationException("New password must be different from your current password.");
		}

		credential.setPassword(bCryptPasswordEncoder.encode(newPassword));
		userRepository.saveAndFlush(user);

		log.info("Password changed successfully for user: {} ({}) from {} with IP: {}",
				user.getEmail(),
				user.getParticipantId(),
				WebUtil.getDeviceDetails(),
				WebUtil.getClientIpAddress());

		auditEventPublisher.publishSuccess(AuditAction.PASSWORD_CHANGED, AUDIT_RESOURCE_TYPE, userId, null);
	}

	@Transactional
	public void updateUserStatus(String clientId, StatusUpdateDto requestDto) {

		var userOptional = userRepository.findFirstByParticipantIdAndId(clientId, requestDto.getId());

		if (userOptional.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND,
					String.format("Failed to locate requested user with id: %s", requestDto.getId()));
		}

		var user = userOptional.get();
		var previousStatus = user.isActive() ? "ACTIVE" : "INACTIVE";
		var newStatus = Status.ACTIVE == requestDto.getStatus() ? "ACTIVE" : "INACTIVE";

		// Get current user for audit
		var currentUser = WebUtil.getCurrentUser();
		String modifiedBy = currentUser != null
				? currentUser.getFirstName() + " " + currentUser.getLastName()
				: "Unknown";

		log.info("Updating user status: userId={}, clientId={}, status={} -> {}, modifiedBy={}",
				requestDto.getId(), clientId, previousStatus, newStatus, modifiedBy);

		boolean activating = Status.ACTIVE == requestDto.getStatus();
		user.setActive(activating);

		if (Objects.nonNull(user.getCredential())) {
			user.getCredential().setActive(activating);
		}

		userRepository.saveAndFlush(user);

		log.info("Updated user status: userId={}, userName={} {}, status={}, modifiedBy={}",
				user.getId(), user.getFirstName(), user.getLastName(), newStatus, modifiedBy);

		var event = AuditEvent.builder()
				.action(activating ? AuditAction.USER_ENABLED : AuditAction.USER_DISABLED)
				.result(AuditResult.SUCCESS)
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(user.getId())
				.build();
		event.with("changes", Map.of("active", change(previousStatus, newStatus)));
		auditEventPublisher.publish(event);
	}

	@SneakyThrows
	@Transactional
	public User updateUserDetails(String clientId, String userId, UpdateUserDetailsDto request) {

		var userOptional = userRepository.findFirstByParticipantIdAndId(clientId, userId);

		if (userOptional.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND,
					String.format("Failed to locate requested user with id: %s", userId));
		}

		var user = userOptional.get();
		var formattedMsisdn = Util.getFormattedMsisdn(request.getMsisdn());

		// Changed fields, before -> after. Feeds BOTH the log line and the audit record, so the two can
		// never disagree; the audit sanitizer masks the sensitive ones (msisdn) on the way in.
		Map<String, Object> changes = new LinkedHashMap<>();

		if (!Objects.equals(user.getFirstName(), request.getFirstName())) {
			changes.put("firstName", change(user.getFirstName(), request.getFirstName()));
			user.setFirstName(request.getFirstName());
		}

		if (!Objects.equals(user.getLastName(), request.getLastName())) {
			changes.put("lastName", change(user.getLastName(), request.getLastName()));
			user.setLastName(request.getLastName());
		}

		if (!Objects.equals(user.getEmail(), request.getEmail())) {
			changes.put("email", change(user.getEmail(), request.getEmail()));
			user.setEmail(request.getEmail());
		}

		if (!Objects.equals(user.getMsisdn(), formattedMsisdn)) {
			changes.put("msisdn", change(user.getMsisdn(), formattedMsisdn));
			user.setMsisdn(formattedMsisdn);
		}

		// Department (Group) change — blank clears it; a non-blank value must be an existing
		// department of the user's participant (mirrors participantService.findByIdAndValidate).
		String requestedGroupId = (request.getGroupId() != null && !request.getGroupId().isBlank())
				? request.getGroupId() : null;
		if (!Objects.equals(user.getGroupId(), requestedGroupId)) {
			validateGroupExists(requestedGroupId, user.getParticipantId());
			changes.put("groupId", change(user.getGroupId(), requestedGroupId));
			user.setGroupId(requestedGroupId);
		}

		// Username change handling — username is optional on update. The admin user page omits it
		// entirely (immutable there), so a null/blank value means "leave unchanged"; only the back
		// office client user edit sends it, where a real change runs the uniqueness check.
		boolean usernameChanged = false;
		String newUsername = request.getUsername() == null ? null : request.getUsername().trim();

		if (newUsername != null && !newUsername.isEmpty()) {
			String oldUsername = user.getCredential().getUsername();
			if (!Objects.equals(oldUsername.toLowerCase(), newUsername.toLowerCase())) {
				// Check uniqueness (case-insensitive), excluding the user's own credential
				var existingCredential = credentialRepository.findFirstByUsernameIgnoreCase(newUsername);
				if (existingCredential != null && !existingCredential.getId().equals(user.getCredential().getId())) {
					throw new ValidationException("Username already exists");
				}
				changes.put("username", change(oldUsername, newUsername));
				user.getCredential().setUsername(newUsername);
				usernameChanged = true;
			}
		}

		if (changes.isEmpty()) {
			log.info("No changes detected for userId={}, clientId={}", userId, clientId);
			throw new ValidationException("No changes detected");
		}

		log.info("Updating user details for userId={}, clientId={}, changes={}", userId, clientId, changes);

		var savedUser = userRepository.saveAndFlush(user);

		log.info("Updated user details for userId={}", userId);

		var event = AuditEvent.builder()
				.action(AuditAction.USER_UPDATED)
				.result(AuditResult.SUCCESS)
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(userId)
				.build();
		event.with("changes", changes);
		auditEventPublisher.publish(event);

		// Send notification if username changed
		if (usernameChanged) {
			sendUsernameChangeNotification(savedUser, newUsername);
		}

		return savedUser;
	}

	/** One field's before/after, in the shape AuditDiffUtil produces so records read the same everywhere. */
	private Map<String, Object> change(Object before, Object after) {

		Map<String, Object> change = new LinkedHashMap<>();
		change.put(AuditDiffUtil.BEFORE, before);
		change.put(AuditDiffUtil.AFTER, after);
		return change;
	}

	@SneakyThrows
	@Transactional
	public List<UserRoleMatrix> updateUserPermissions(String clientId, String userId, UpdateUserPermissionsDto request) {

		// 1. Fetch user and validate ownership
		var user = userRepository.findFirstByParticipantIdAndId(clientId, userId)
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
						String.format("Failed to locate requested user with id: %s", userId)));

		// The permission picker is a corporate concept. An individual's set is fixed at onboarding
		// (assignUserRole) — editing it could strip APPROVE_TRANSACTION and leave the person unable to
		// complete their own transfers, with no second approver to fall back on.
		if (participantService.isIndividual(clientId)) {
			throw new ValidationException("Individual profiles have a fixed permission set");
		}

		// 2-5. Validate the suffixes and resolve them to Permission rows. Shared with a user's profile
		// links (UserProfileAccessService) so the same ticked boxes can never grant different things
		// here and there. Re-thrown as a 400 to keep this endpoint's long-standing response contract.
		Set<Permission> newPermissions;
		try {
			newPermissions = permissionService.resolveClientPermissions(new HashSet<>(request.getPermissions()));
		} catch (ValidationException e) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
		}

		// 6. Check if any changes
		if (user.getPermissions().equals(newPermissions)) {
			log.info("No changes detected for userId={}, clientId={}", userId, clientId);
			throw new ValidationException("No changes detected");
		}

		// 7. Get current user for audit
		var currentUser = WebUtil.getCurrentUser();
		String modifiedBy = currentUser != null
				? currentUser.getFirstName() + " " + currentUser.getLastName()
				: "Unknown";

		// 8. Audit log - before state
		Set<String> oldPermNames = user.getPermissions().stream()
				.map(p -> p.getName().name())
				.collect(Collectors.toSet());
		Set<String> newPermNames = newPermissions.stream()
				.map(p -> p.getName().name())
				.collect(Collectors.toSet());

		log.info("Updating permissions for userId={}, clientId={}, modifiedBy={}, old={}, new={}",
				userId, clientId, modifiedBy, oldPermNames, newPermNames);

		// 9. Update and save
		user.setPermissions(newPermissions);
		userRepository.saveAndFlush(user);

		// 10. Audit log - after state
		log.info("Updated permissions for userId={}, modifiedBy={}, permissions={}", userId, modifiedBy, newPermNames);

		// 11. Return updated matrix for UI
		return permissionService.getUserRoleMatrix(user.getPermissions());
	}

	public void initiatePasswordReset(String userId, String clientId) {

		var optionalUser = get(userId);

		if (optionalUser.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND,
					String.format("Failed to locate requested resource with id: %s", userId));
		}

		sendPasswordResetNotification(optionalUser.get(), false);

	}

	// The fixed retail permission set every individual holds. Referenced by assignUserRole (onboarding)
	// AND applyIndividualPermissionSet (corporate conversion), so the two can never diverge — a mismatch
	// would give converted individuals a different mandate from onboarded ones. APPROVE_TRANSACTION is
	// mandatory: the individual self-approves, and authorizeAction demands it even for SIMPLE completion.
	private static final List<SystemPermission> INDIVIDUAL_PERMISSIONS = List.of(
			SystemPermission.ROLE_CLIENT,
			SystemPermission.ROLE_CLIENT_ACCOUNT_BALANCE,
			SystemPermission.ROLE_CLIENT_ACCOUNT_STATEMENT,
			SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION,
			SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION,
			SystemPermission.ROLE_CLIENT_VIEW_TRANSACTIONS);

	/**
	 * Replaces a user's mandate with the fixed individual permission set — used when a corporate is
	 * converted to an individual. Clears any corporate permissions and roles first: the individual set is
	 * absolute, and a leftover corporate permission (say BATCH_INITIATE) would outlive the conversion and
	 * be reachable the moment the client feature matrix ever re-enabled that capability. The
	 * SessionValidityInterceptor re-issues the principal on the user's next request, so a converted user's
	 * authorities change live, not at next sign-in.
	 */
	@Transactional
	@CacheEvict(value = "userCache", allEntries = true)
	public void applyIndividualPermissionSet(User user) {

		if (user.getRoles() != null) {
			user.getRoles().clear();
		}
		if (user.getPermissions() == null) {
			user.setPermissions(new HashSet<>());
		} else {
			user.getPermissions().clear();
		}
		INDIVIDUAL_PERMISSIONS.forEach(permission ->
				permissionService.getPermissionByName(permission).ifPresent(p -> user.getPermissions().add(p)));

		userRepository.saveAndFlush(user);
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
			// An individual gets a fixed retail set, never the corporate permission picker's selection —
			// any userPermissions on the request are deliberately ignored. APPROVE_TRANSACTION is not
			// optional here: the individual is their own approver, and authorizeAction's per-action
			// permission check demands ROLE_CLIENT + ROLE_CLIENT_APPROVE_TRANSACTION even for the SIMPLE
			// self-approval that completes their own transfer.
			case INDIVIDUAL -> permissions.addAll(INDIVIDUAL_PERMISSIONS);
			case BACK_OFFICE -> assignBackOfficeRoles(user);
		}

		if (!CollectionUtils.isEmpty(permissions)) {
			// A User built with the Lombok builder — as onboardIndividual does — has a NULL permission set:
			// the field has no initializer, and only the DTO mapper the admin screens go through allocates
			// one. Assign into it without this and provisioning dies on a NullPointerException.
			if (user.getPermissions() == null) {
				user.setPermissions(new HashSet<>());
			}
			permissions.forEach(permission -> {
				var permissionOptional = permissionService.getPermissionByName(permission);
				permissionOptional.ifPresent(p -> user.getPermissions().add(p));
			});
		}
	}

	/**
	 * Back office users get roles, not permission rows — authorities come from
	 * the union built at login. The initial admin is the one exception: it
	 * carries the ROLE_ADMIN permission directly and no roles.
	 */
	@SneakyThrows
	private void assignBackOfficeRoles(User user) {

		var roles = new HashSet<Role>();

		if (!CollectionUtils.isEmpty(user.getUserRoles())) {
			for (String roleId : user.getUserRoles()) {
				var role = roleService.get(roleId)
						.orElseThrow(() -> new ValidationException(
								String.format("Unknown role: %s", roleId)));
				roles.add(role);
			}
		}

		validateGroupExists(user.getGroupId(), user.getParticipantId());
		user.setRoles(roles);
	}

	/**
	 * Ensures a department id, when present, is an existing group of the participant
	 * (mirrors participantService.findByIdAndValidate). Blank/null means "no department"
	 * (admin / system support) and is always valid.
	 */
	@SneakyThrows
	private void validateGroupExists(String groupId, String participantId) {

		if (groupId == null || groupId.isBlank()) {
			return;
		}
		if (groupRepository.findByIdAndParticipantId(groupId, participantId).isEmpty()) {
			throw new ValidationException("Invalid department selected");
		}
	}

	/**
	 * Replaces a back office user's role set. Authorities rebuild at the user's
	 * next login — an active session keeps its current authorities.
	 */
	@SneakyThrows
	@Transactional
	public User updateUserRoles(String participantId, String userId, List<String> roleIds) {

		var user = userRepository.findFirstByParticipantIdAndId(participantId, userId)
				.orElseThrow(() -> new ValidationException("User not found"));

		var previousRoles = roleNames(user.getRoles());

		var roles = new HashSet<Role>();
		for (String roleId : roleIds) {
			var role = roleService.get(roleId)
					.orElseThrow(() -> new ValidationException(String.format("Unknown role: %s", roleId)));
			roles.add(role);
		}

		user.setRoles(roles);
		var saved = userRepository.saveAndFlush(user);

		recordRoleChange(userId, previousRoles, roleNames(roles));

		return saved;
	}

	private List<String> roleNames(Set<Role> roles) {

		return CollectionUtils.isEmpty(roles)
				? List.of()
				: roles.stream().map(Role::getName).sorted().toList();
	}

	/**
	 * A role change is what someone is now ALLOWED to do, so both directions matter: an addition is a
	 * grant, a removal is a revocation, and one edit can be both at once. Publishing two records
	 * rather than a single "roles updated" keeps a search for ROLE_ASSIGNED honest.
	 */
	private void recordRoleChange(String userId, List<String> before, List<String> after) {

		var granted = after.stream().filter(role -> !before.contains(role)).toList();
		var revoked = before.stream().filter(role -> !after.contains(role)).toList();

		if (!granted.isEmpty()) {
			var event = AuditEvent.builder()
					.action(AuditAction.ROLE_ASSIGNED)
					.result(AuditResult.SUCCESS)
					.resourceType(AUDIT_RESOURCE_TYPE)
					.resourceId(userId)
					.build();
			event.with("roles", granted);
			event.with("changes", change(before, after));
			auditEventPublisher.publish(event);
		}

		if (!revoked.isEmpty()) {
			var event = AuditEvent.builder()
					.action(AuditAction.ROLE_REVOKED)
					.result(AuditResult.SUCCESS)
					.resourceType(AUDIT_RESOURCE_TYPE)
					.resourceId(userId)
					.build();
			event.with("roles", revoked);
			event.with("changes", change(before, after));
			auditEventPublisher.publish(event);
		}
	}

	/** Users still carrying retired ROLE_BACK_OFFICE_* permission rows. */
	@Transactional(readOnly = true)
	public List<User> findUsersHoldingLegacyBackOfficePermissions() {

		var legacyValues = Arrays.stream(SystemPermission.values())
				.filter(p -> PermissionScope.LEGACY == p.getScope())
				.toList();
		return userRepository.findDistinctByPermissions_NameIn(legacyValues);
	}

	/**
	 * Converts one user from the retired role-bundle model to roles: each
	 * legacy permission row becomes its seeded role, migrated rows are removed,
	 * and a user left with no role at all falls back to Auditor (the read-only
	 * floor) pending manual reassignment. Idempotent — a user with no legacy
	 * rows is untouched, so re-running on every boot is safe.
	 *
	 * Bundles with no seeded equivalent (ROLE_BACK_OFFICE_ADMIN) are kept and
	 * reported at WARN each boot until ops reassigns and removes them.
	 */
	@Transactional
	public void migrateLegacyBackOfficePermissions(String userId) {

		var user = userRepository.findById(userId).orElse(null);
		if (Objects.isNull(user)) {
			return;
		}

		var legacyRows = user.getPermissions().stream()
				.filter(p -> PermissionScope.LEGACY == p.getName().getScope())
				.collect(Collectors.toSet());
		if (legacyRows.isEmpty()) {
			return;
		}

		if (Objects.isNull(user.getRoles())) {
			user.setRoles(new HashSet<>());
		}

		for (Permission legacyRow : legacyRows) {
			var legacy = legacyRow.getName();
			var seeded = Arrays.stream(SeededRole.values())
					.filter(role -> legacy == role.getLegacyBundle())
					.findFirst();

			if (seeded.isPresent()) {
				roleService.getByName(seeded.get().getDisplayName()).ifPresent(user.getRoles()::add);
				user.getPermissions().remove(legacyRow);
			} else if (SystemPermission.ROLE_BACK_OFFICE == legacy) {
				// base marker only ever granted alongside a bundle; carries no meaning of its own
				user.getPermissions().remove(legacyRow);
			} else {
				log.warn("User {} ({}) holds retired bundle {} with no seeded equivalent — reassign manually",
						user.getId(), user.getEmail(), legacy);
			}
		}

		if (user.getRoles().isEmpty()) {
			roleService.getByName(SeededRole.AUDITOR.getDisplayName()).ifPresent(user.getRoles()::add);
			log.warn("User {} ({}) had only base back office access — defaulted to read-only Auditor; " +
					"confirm the correct role with operations", user.getId(), user.getEmail());
		}

		userRepository.saveAndFlush(user);
		log.info("Migrated user {} to role(s): {}", user.getId(),
				user.getRoles().stream().map(Role::getName).collect(Collectors.joining(", ")));
	}

	// userCache holds getNumberOfUsers(). Its 1h TTL (hazelcast.yaml) is only a safety net —
	// without eviction on every create/delete the count would be stale for up to an hour.
	// deleteUser carries its own evict because an internal delete() call would bypass this
	// proxy annotation.
	@Override
	@CacheEvict(value = "userCache", allEntries = true)
	public void delete(String id) {

		var optionalUser = get(id);

		if (optionalUser.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND,
					String.format("Failed to locate requested resource with id: %s", id));
		}

		var user = optionalUser.get();
		user.setDeleted(LocalDateTime.now());

		if (!Objects.isNull(user.getCredential())) {
			user.getCredential().setDeleted(LocalDateTime.now());
		}

		super.post(user);
	}

	@Override
	public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {

		var user = userRepository.findFirstByCredential_Username(email);

		if (user == null) {
			// SECURITY: Perform dummy BCrypt comparison to prevent timing-based username enumeration
			// BCrypt is intentionally slow (~100ms), making timing attacks impractical
			bCryptPasswordEncoder.matches("dummy-password", DUMMY_PASSWORD_HASH);
			throw new UsernameNotFoundException("Invalid user credentials");
		}

		var participantOptional = participantService.get(user.getParticipantId());

		if (participantOptional.isEmpty()) {
			throw new UsernameNotFoundException("Invalid client");
		}

		// Login always lands on the user's HOME profile, with the mandate on their own row.
		return buildPrincipal(user, participantOptional.get(), user.getPermissions(), user.getRoles());
	}

	/**
	 * Builds the session principal for a user AT a given profile.
	 *
	 * Login calls this with the default profile and the user's own permissions/roles. A profile switch calls it
	 * with the target profile and THAT link's permissions, which is the whole mechanism: the principal is the
	 * single source of the active profile, and everything downstream — account scoping, the approval engine,
	 * the participant's own authType, tiered limits, audit capture — already reads it and needs no change.
	 *
	 * The permissions/roles are passed in rather than read off the user precisely so the two callers can
	 * differ: a view-only link must yield view-only authorities even for someone who is a full signatory at
	 * home. Nothing is ever unioned across profiles.
	 */
	public AuthenticatedUser buildPrincipal(User user, Participant participant,
	                                        Set<Permission> permissions, Set<Role> roles) {

		var credential = user.getCredential();
		var preferredTokenDeliveryChannel = TokenDeliveryChannel.EMAIL;

		if (Objects.nonNull(user.getPreferedTokenDeliveryChannel())) {
			preferredTokenDeliveryChannel = user.getPreferedTokenDeliveryChannel();
		} else {
			log.warn("Preferred Token Delivery Channel not configured for user {} {}, defaulting to {}",
					user.getFirstName(), user.getLastName(), preferredTokenDeliveryChannel);
		}

		// Resolve the department name once at login so the principal carries it for filtering
		// and display without a per-request lookup. Null for users with no department.
		String groupName = user.getGroupId() == null ? null :
				groupRepository.findById(user.getGroupId()).map(g -> g.getName()).orElse(null);

		return AuthenticatedUser.builder()
				.id(user.getId())
				.created(user.getCreated())
				.participantId(participant.getId())
				.participantName(participant.getName())
				// Always the user's OWN profile, never the one being switched into — this is what a switch
				// back home is resolved against.
				.homeParticipantId(user.getParticipantId())
				.groupId(user.getGroupId())
				.groupName(groupName)
				.firstName(user.getFirstName())
				.lastName(user.getLastName())
				.email(user.getEmail())
				.msisdn(user.getMsisdn())
				.username(credential.getUsername())
				.password(credential.getPassword())
				.isEnabled(user.isActive())
				.isAccountNonLocked(!credential.isLocked())
				.isCredentialsNonExpired(credential.isActive())
				.isTermsAccepted(user.isTermsAccepted())
				.termsAcceptedDate(user.getTermsAcceptedDate())
				.isTwoFactorAuthEnabled(user.isTwoFactorAuthEnabled())
				.isAccountNonExpired(user.isActive())
				// Reads the flag off the profile being entered, not the user's home one, so a switch into
				// a supplier-enabled company lights up invoice discounting there — and a switch back out
				// of one takes it away again.
				.invoiceDiscountingSupplierEnabled(participant.isInvoiceDiscountingSupplierEnabled())
				.authorities(getAuthorities(permissions, roles))
				.preferedTokenDeliveryChannel(preferredTokenDeliveryChannel)
				.build();
	}

	@Override
	@CacheEvict(value = "userCache", allEntries = true)
	public User post(User user) {

		validateUser(user);
		assignUserRole(user);

		user.setTwoFactorAuthEnabled(serviceConfig.isTwoFactorAuthEnabled());

		user = super.post(user);
		sendPasswordResetNotification(user, true);

		var event = AuditEvent.builder()
				.action(AuditAction.USER_CREATED)
				.result(AuditResult.SUCCESS)
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(user.getId())
				.build();
		event.with("createdUsername", user.getCredential() == null ? null : user.getCredential().getUsername());
		event.with("email", user.getEmail());
		event.with("participantId", user.getParticipantId());
		event.with("roles", roleNames(user.getRoles()));
		auditEventPublisher.publish(event);

		return user;
	}

	@Cacheable(value = "userCache", key = "#root.methodName")
	public long getNumberOfUsers() {

		return userRepository.count();
	}

	@Async
	public void sendPasswordResetNotification(User user, boolean isNewUser) {

		var passwordResetToken = PasswordResetToken.builder()
				.userId(user.getId())
				.token(ServiceUtils.generateToken())
				.expiryDate(LocalDateTime.now().plusHours(24))
				.build();

		resetTokenRepository.saveAndFlush(passwordResetToken);

		// Only a genuine reset request — the same method also mails a brand new user their welcome link,
		// which is part of USER_CREATED, not a password reset.
		if (!isNewUser) {
			// Runs on an async thread with no security context (a forgotten password has no session
			// either), so the user is named from the argument rather than looked up.
			var event = AuditEvent.builder()
					.action(AuditAction.PASSWORD_RESET_REQUESTED)
					.result(AuditResult.SUCCESS)
					.userId(user.getId())
					.participantId(user.getParticipantId())
					.resourceType(AUDIT_RESOURCE_TYPE)
					.resourceId(user.getId())
					.build();
			auditEventPublisher.publish(event);
		}

		var messageBuilder = new StringBuilder("<div style='padding-right:30px;padding-left:30px;" +
				"padding-bottom:20px;width:75%;padding-top:20px;font-family:Verdana'>");
		messageBuilder.append(String.format("Hello %s,<br/><br/>", user.getFirstName()));

		if (isNewUser) {
			messageBuilder.append("We are pleased to provide you with access to our online banking platform.");
			messageBuilder.append(String.format("<h4>Your username is: %s</h4>", user.getCredential().getUsername()));
		} else {
			messageBuilder.append("We have received a request to reset the password for your online banking profile.");
		}

		messageBuilder.append("<p>To secure your account, please use the link below to reset your password:</p>");
		messageBuilder.append(String.format("<h4><a href='%s%s%s'>Click To Reset Your Password</a> - Link expires " +
						"after 24 hours.<h4/>", serviceConfig.getAppBaseUrl(),
				"auth/change-password/", passwordResetToken.getToken()));
		messageBuilder.append("<p>For your security, please do not share your username or password reset link with " +
				"anyone. <br/>InnBucks will never call, email or text you asking for your credentials.</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>");

		String subject;

		if (isNewUser) {
			subject = String.format("Welcome to %s", serviceConfig.getAppName());
		} else {
			subject = String.format("Password Reset Request for %s", serviceConfig.getAppName());
		}


		notificationService.sendEmail(new String[]{user.getEmail()}, subject, messageBuilder.toString(), true);
	}

	/**
	 * Sends email notification when username is changed.
	 * Called after successful username update.
	 * Note: Email sending is async via NotificationService.sendEmail().
	 *
	 * @param user The user whose username was changed
	 * @param newUsername The new username
	 */
	private void sendUsernameChangeNotification(User user, String newUsername) {
		String subject = "InnBucks Online Banking Profile Updated";
		String content = ServiceUtils.getUsernameChangeEmailNotification(user.getFirstName(), newUsername);

		notificationService.sendEmail(new String[]{user.getEmail()}, subject, content, true);

		log.info("Sent username change notification to userId={}, email={}", user.getId(), user.getEmail());
	}

	@SneakyThrows
	private void validateUser(User user) {

//the below is no longer needed because of multiple profiles under same people
//		var existingUser = userRepository.findFirstByEmail(user.getEmail());
//
//		if (existingUser != null) {
//			throw new ValidationException(String.format("User with email: %s already exists",
//					existingUser.getEmail()));
//		}

		validateSingleUserForIndividual(user.getParticipantId());

		credentialService.validateCredential(user.getCredential());

	}

	/**
	 * An individual profile is one person: exactly one login user, created with the profile. A second
	 * user would also be a second approver, quietly turning a self-approving retail profile into an
	 * unintended maker-checker one. The generic client user endpoints are shared with corporates, so
	 * the cap is enforced here rather than at any single controller.
	 */
	@SneakyThrows
	private void validateSingleUserForIndividual(String participantId) {

		if (!participantService.isIndividual(participantId)) {
			return;
		}

		if (userRepository.countAllByParticipantId(participantId) > 0) {
			throw new ValidationException("An individual profile can only have one user");
		}
	}

	@Transactional(readOnly = true)
	public List<User> getUsers() {

		return userRepository.findAll();
	}

	/**
	 * Permanently deletes a user by setting the deleted timestamp.
	 * Deleted users will not appear in queries due to @Where(clause = "deleted is null").
	 * This is a soft delete - the record remains in the database for audit purposes.
	 *
	 * Business Rules:
	 * - Cannot delete yourself
	 * - Preserves all related data (transactions, batches, approvals)
	 * - Also soft-deletes the associated credential to free up the username
	 *
	 * @param clientId The participant ID (corporate/retail client)
	 * @param userId The user ID to delete
	 * @throws ResponseStatusException 404 if user not found, 403 if trying to delete self
	 * @throws ValidationException if deleting the user would break an approval level's quorum
	 */
	@SneakyThrows
	@Transactional
	@CacheEvict(value = "userCache", allEntries = true)
	public void deleteUser(String clientId, String userId) {
		// 1. Fetch user and validate ownership
		var user = userRepository.findFirstByParticipantIdAndId(clientId, userId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));

		// 2. Business rule: Cannot delete yourself
		String currentUserId = WebUtil.getCurrentUser().getId();
		if (userId.equals(currentUserId)) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN,
				"Cannot delete yourself. Please have another administrator perform this action.");
		}

		// 3. Approval-authority guard: approvals for a level come from users AT OR ABOVE it, so
		// deleting an approver shrinks the qualifying pool of every level at or below theirs.
		// Block when any level's quorum would exceed its remaining pool — actions routed there
		// would stall with no UI signal. Direct back office to update the levels first.
		List<ApprovalTier> tiers = approvalTierRepository.findAllByParticipantIdOrderByTierLevelAsc(clientId);
		int userLevel = tiers.stream()
				.filter(t -> t.getMembers() != null && t.getMembers().stream()
						.anyMatch(m -> userId.equals(m.getId())))
				.mapToInt(ApprovalTier::getTierLevel)
				.max().orElse(0);
		if (userLevel > 0) {
			for (ApprovalTier tier : tiers) {
				if (tier.getTierLevel() > userLevel) {
					continue;   // pools above the user's level are unaffected by their removal
				}
				int level = tier.getTierLevel();
				long remaining = tiers.stream()
						.filter(t -> t.getTierLevel() >= level && t.getMembers() != null)
						.flatMap(t -> t.getMembers().stream())
						.map(User::getId)
						.distinct()
						.filter(id -> !userId.equals(id))
						.count();
				if (tier.getRequiredApprovals() > remaining) {
					// ValidationException (not ResponseStatusException): the core advice returns
					// the message as a plain-text 400 body the delete toaster can display. A
					// status-only error would error-dispatch to /error and the explanation would
					// never reach the back office.
					throw new ValidationException(String.format(
							"User is an approver with approval level %d; deleting them would leave "
									+ "level %d ('%s') with only %d qualifying approver(s) for its %d "
									+ "required approval(s). Update the approval levels before deleting this user.",
							userLevel, level, tier.getName(), remaining, tier.getRequiredApprovals()));
				}
			}
		}

		// 4. Get current user details for audit log
		String deletedBy = WebUtil.getCurrentUser().getFullName();
		String fullName = user.getFirstName() + " " + user.getLastName();
		String loginUsername = user.getCredential() != null ? user.getCredential().getUsername() : "N/A";

		// 5. Soft delete - set deleted timestamp on both user and credential
		LocalDateTime now = LocalDateTime.now();
		user.setDeleted(now);
		if (user.getCredential() != null) {
			user.getCredential().setDeleted(now);
		}
		userRepository.saveAndFlush(user);

		// 6. Audit log
		log.info("Permanently deleted user: userId={}, fullName={}, email={}, loginUsername={}, clientId={}, deletedBy={}",
			userId, fullName, user.getEmail(), loginUsername, clientId, deletedBy);

		// The deleted user's own name and login, NOT the deleter's — the publisher stamps who did it.
		var event = AuditEvent.builder()
				.action(AuditAction.USER_DELETED)
				.result(AuditResult.SUCCESS)
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(userId)
				.build();
		event.with("deletedUserFullName", fullName);
		event.with("deletedUsername", loginUsername);
		event.with("email", user.getEmail());
		auditEventPublisher.publish(event);
	}

	@Override
	public JpaCrudRepository<User> getRepository() {

		return userRepository;
	}
}
