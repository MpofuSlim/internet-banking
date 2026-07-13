package zw.co.innbucks.online.banking.service.impl;

import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.dto.ProfileAccessDto;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.domain.model.Role;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.repository.UserRepository;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.ProfileSwitchService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.UserProfileAccessService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Slf4j
@Service
@Transactional(readOnly = true)
public class ProfileSwitchServiceImpl implements ProfileSwitchService {

	private static final String AUDIT_RESOURCE_TYPE = "User";

	private final UserRepository             userRepository;
	private final ParticipantService         participantService;
	private final UserProfileAccessService profileAccessService;
	private final UserService                userService;
	private final SystemSettingService       systemSettingService;
	private final AuditEventPublisher        auditEventPublisher;

	public ProfileSwitchServiceImpl(UserRepository userRepository,
	                                ParticipantService participantService,
	                                UserProfileAccessService profileAccessService,
	                                UserService userService,
	                                SystemSettingService systemSettingService,
	                                AuditEventPublisher auditEventPublisher) {

		this.userRepository = userRepository;
		this.participantService = participantService;
		this.profileAccessService = profileAccessService;
		this.userService = userService;
		this.systemSettingService = systemSettingService;
		this.auditEventPublisher = auditEventPublisher;
	}

	@Override
	@SneakyThrows
	public ProfileAccessDto switchProfile(String targetParticipantId) {

		var current = WebUtil.getCurrentUser();

		if (current == null) {
			throw new ValidationException("No active session");
		}

		String userId = current.getId();
		String fromId = current.getParticipantId();
		String fromName = current.getParticipantName();

		if (!systemSettingService.isFeatureEnabled(SystemSettingService.MULTI_PROFILE_ACCESS_ENABLED_KEY)) {
			throw denied("Multi-profile access is not enabled", userId, fromId, targetParticipantId);
		}

		// Re-read the user rather than trusting the principal: the principal was built when the session
		// began and says nothing about links granted, changed or revoked since.
		var user = userRepository.findById(userId)
				.orElseThrow(() -> denied("User not found", userId, fromId, targetParticipantId));

		// A session can outlive the account behind it. Deactivating a user must not leave them able to keep
		// switching between profiles until they happen to log out.
		if (!user.isActive()) {
			throw denied("User is not active", userId, fromId, targetParticipantId);
		}

		var participant = participantService.get(targetParticipantId)
				.orElseThrow(() -> denied("Profile not found", userId, fromId, targetParticipantId));

		if (!participant.isActive()) {
			throw denied("Profile is not active", userId, fromId, targetParticipantId);
		}

		boolean home = Objects.equals(user.getParticipantId(), targetParticipantId);

		// THE authorisation gate. Home is always permitted (it is the user's own profile); anything else
		// demands an ACTIVE link, read fresh from the database on every single switch. A suspended link
		// stops here, and so does a participantId the caller simply made up.
		Set<Permission> permissions;
		Set<Role> roles;

		if (home) {
			permissions = user.getPermissions();
			roles = user.getRoles();
		} else {
			var link = profileAccessService.findActiveAccess(userId, targetParticipantId)
					.orElseThrow(() -> denied("No active access to this profile",
							userId, fromId, targetParticipantId));

			// The link's mandate ALONE — never unioned with the home mandate, or a signatory at the parent
			// would silently become a signatory at every subsidiary they can merely view.
			permissions = link.getPermissions();
			roles = Set.of();
		}

		reissuePrincipal(user, participant, permissions, roles);

		auditEventPublisher.publishSuccess(AuditAction.PROFILE_SWITCHED, AUDIT_RESOURCE_TYPE, userId,
				switchDetails(fromId, fromName, participant, home));

		log.info("User {} switched profile from {} to {} ({})",
				userId, fromId, targetParticipantId, participant.getName());

		return ProfileAccessDto.builder()
				.participantId(participant.getId())
				.participantName(participant.getName())
				.participantType(participant.getParticipantType())
				.home(home)
				.active(true)
				.build();
	}

	@Override
	public boolean isActiveProfileStillPermitted() {

		var current = WebUtil.getCurrentUser();

		if (current == null) {
			return true;   // nothing to police; the auth filters own this case
		}

		// Acting as yourself is not access anyone can withdraw here.
		if (Objects.equals(current.getParticipantId(), current.getHomeParticipantId())) {
			return true;
		}

		if (!systemSettingService.isFeatureEnabled(SystemSettingService.MULTI_PROFILE_ACCESS_ENABLED_KEY)) {
			return false;
		}

		// The user themselves may have been deactivated since the switch — a live session must not outlive
		// that either.
		var user = userRepository.findById(current.getId()).orElse(null);

		if (user == null || !user.isActive()) {
			return false;
		}

		var participant = participantService.get(current.getParticipantId()).orElse(null);

		if (participant == null || !participant.isActive()) {
			return false;
		}

		return profileAccessService.findActiveAccess(current.getId(), current.getParticipantId()).isPresent();
	}

	@Override
	@SneakyThrows
	public void returnToHomeProfile() {

		var current = WebUtil.getCurrentUser();

		if (current == null) {
			return;
		}

		var user = userRepository.findById(current.getId())
				.orElseThrow(() -> new ValidationException("User not found"));

		if (!user.isActive()) {
			throw new ValidationException("User is not active");
		}

		var home = participantService.get(user.getParticipantId())
				.orElseThrow(() -> new ValidationException("Default profile not found"));

		reissuePrincipal(user, home, user.getPermissions(), user.getRoles());

		// Audited: a session silently changing which profile it acts as is exactly the kind of event the
		// trail must be able to explain afterwards, even when the system did it rather than the user.
		auditEventPublisher.publishSuccess(AuditAction.PROFILE_SWITCHED, AUDIT_RESOURCE_TYPE, user.getId(),
				switchDetails(current.getParticipantId(), current.getParticipantName(), home, true));

		log.info("Returned user {} to their own profile {}", user.getId(), user.getParticipantId());
	}

	/**
	 * Installs the rebuilt principal on the CURRENT SecurityContext.
	 *
	 * Deliberately mutates the existing context rather than calling {@code SecurityContextHolder.setContext(new …)}:
	 * under Spring Security 6 the context handed out here IS the instance the session holds, so setting the
	 * authentication on it writes through to the session, whereas a replacement context is never saved and the
	 * switch would silently vanish on the next request. This mirrors the one other in-place principal swap in
	 * the codebase, {@link UserService#acceptTerms}.
	 *
	 * The session itself is untouched, which is the point: the {@code multiFactorAuthenticated} attribute
	 * survives, so a switch does not re-challenge a user who already passed 2FA at login.
	 */
	private void reissuePrincipal(User user, Participant participant,
	                              Set<Permission> permissions, Set<Role> roles) {

		var principal = userService.buildPrincipal(user, participant, permissions, roles);

		var authentication = new UsernamePasswordAuthenticationToken(
				principal, null, principal.getAuthorities());

		SecurityContextHolder.getContext().setAuthentication(authentication);
	}

	/**
	 * Records the refusal, then hands the exception back to be thrown. DENIED is written immediately rather
	 * than on commit — a refused switch is exactly the event worth keeping, and it must not disappear with
	 * the transaction it rolled back.
	 */
	private ValidationException denied(String reason, String userId, String fromId, String toId) {

		var details = new LinkedHashMap<String, Object>();
		details.put("userId", userId);
		details.put("fromParticipantId", fromId);
		details.put("toParticipantId", toId);

		auditEventPublisher.publishDenied(AuditAction.PROFILE_SWITCHED, reason, details);

		log.warn("Refused profile switch for user {} from {} to {}: {}", userId, fromId, toId, reason);

		return new ValidationException(reason);
	}

	private Map<String, Object> switchDetails(String fromId, String fromName, Participant to, boolean home) {

		var details = new LinkedHashMap<String, Object>();
		details.put("fromParticipantId", fromId);
		details.put("fromProfileName", fromName);
		details.put("toParticipantId", to.getId());
		details.put("toProfileName", to.getName());
		details.put("home", home);
		return details;
	}
}
