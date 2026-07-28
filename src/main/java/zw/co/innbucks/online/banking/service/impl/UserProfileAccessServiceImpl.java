package zw.co.innbucks.online.banking.service.impl;

import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.dto.ProfileAccessDto;
import zw.co.innbucks.online.banking.domain.dto.DuplicateUserDto;
import zw.co.innbucks.online.banking.domain.dto.LinkableProfileDto;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.domain.model.UserProfileAccess;
import zw.co.innbucks.online.banking.repository.QueuedActionRepository;
import zw.co.innbucks.online.banking.repository.UserProfileAccessRepository;
import zw.co.innbucks.online.banking.repository.UserRepository;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.PermissionService;
import zw.co.innbucks.online.banking.service.UserProfileAccessService;
import zw.co.innbucks.online.banking.util.ServiceUtils;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.stream.Collectors;

@Slf4j
@Service
@Transactional
public class UserProfileAccessServiceImpl implements UserProfileAccessService {

	private static final String AUDIT_RESOURCE_TYPE = "ProfileAccess";

	/** The one capability that decides whether a pending-approvals count means anything to this user. */
	private static final String APPROVE_TRANSACTION = "APPROVE_TRANSACTION";

	// An action is "open" when it is none of these. Stated as the terminal set so a future intermediate
	// status counts as open by default rather than disappearing from the badge unnoticed.
	private static final EnumSet<ActionStatus> TERMINAL_ACTION_STATUSES = EnumSet.of(
			ActionStatus.APPROVED, ActionStatus.REJECTED, ActionStatus.CANCELLED, ActionStatus.EXPIRED);

	private final UserProfileAccessRepository linkRepository;
	private final UserRepository               userRepository;
	private final QueuedActionRepository       queuedActionRepository;
	private final ParticipantService           participantService;
	private final PermissionService            permissionService;
	private final ClientAccountService         clientAccountService;
	private final ClientFeatureService         clientFeatureService;
	private final AuditEventPublisher          auditEventPublisher;

	public UserProfileAccessServiceImpl(UserProfileAccessRepository linkRepository,
	                                      UserRepository userRepository,
	                                      QueuedActionRepository queuedActionRepository,
	                                      ParticipantService participantService,
	                                      PermissionService permissionService,
	                                      ClientAccountService clientAccountService,
	                                      ClientFeatureService clientFeatureService,
	                                      AuditEventPublisher auditEventPublisher) {

		this.linkRepository = linkRepository;
		this.userRepository = userRepository;
		this.queuedActionRepository = queuedActionRepository;
		this.participantService = participantService;
		this.permissionService = permissionService;
		this.clientAccountService = clientAccountService;
		this.clientFeatureService = clientFeatureService;
		this.auditEventPublisher = auditEventPublisher;
	}

	@Override
	@SneakyThrows
	public ProfileAccessDto grantAccess(String userId, String participantId, Set<String> permissionSuffixes) {

		requireFeatureEnabled(AuditAction.PROFILE_ACCESS_GRANTED, userId,
				Map.of("userId", userId, "participantId", participantId));

		var user = requireClientUser(userId, AuditAction.PROFILE_ACCESS_GRANTED);
		var participant = requireLinkableParticipant(participantId, AuditAction.PROFILE_ACCESS_GRANTED, userId);

		// The home membership already lives on the user row. A link to it would be a second, competing
		// mandate for the same profile — the switch would then have two answers to "what can they do here?"
		if (Objects.equals(user.getParticipantId(), participantId)) {
			throw denied(AuditAction.PROFILE_ACCESS_GRANTED, "Profile is already the user's default profile",
					Map.of("userId", userId, "participantId", participantId));
		}

		// A suspended link is still a link. Reactivate it (setAccessActive) rather than creating a second row:
		// the partial unique index would reject the insert anyway, and re-linking must not silently discard
		// the record of who granted the access the first time.
		if (linkRepository.findFirstByUserIdAndParticipantId(userId, participantId).isPresent()) {
			throw denied(AuditAction.PROFILE_ACCESS_GRANTED,
					"User is already linked to this profile — restore the existing link instead",
					Map.of("userId", userId, "participantId", participantId));
		}

		Set<Permission> permissions = permissionService.resolveClientPermissions(permissionSuffixes);

		var link = linkRepository.saveAndFlush(UserProfileAccess.builder()
				.userId(userId)
				.participantId(participantId)
				.permissions(permissions)
				.active(true)
				.linkedBy(WebUtil.getUserId())
				.build());

		auditEventPublisher.publishSuccess(AuditAction.PROFILE_ACCESS_GRANTED, AUDIT_RESOURCE_TYPE, link.getId(),
				linkDetails(user, participant, permissions));

		log.info("Linked userId={} to participantId={} with permissions={}",
				userId, participantId, permissionNames(permissions));

		return toDto(link, participant, false);
	}

	@Override
	@SneakyThrows
	public ProfileAccessDto updateAccess(String userId, String linkId, Set<String> permissionSuffixes) {

		requireFeatureEnabled(AuditAction.PROFILE_ACCESS_CHANGED, userId, Map.of("userId", userId, "linkId", linkId));

		var link = requireOwnedLink(userId, linkId, AuditAction.PROFILE_ACCESS_CHANGED);
		var before = permissionNames(link.getPermissions());

		Set<Permission> permissions = permissionService.resolveClientPermissions(permissionSuffixes);
		link.setPermissions(permissions);
		link = linkRepository.saveAndFlush(link);

		var after = permissionNames(permissions);

		// publishChange records both sides: "who can do what here" is exactly the question this trail is
		// asked six months later, and the new set alone cannot answer what was taken away.
		auditEventPublisher.publishChange(AuditAction.PROFILE_ACCESS_CHANGED,
				AUDIT_RESOURCE_TYPE, link.getId(),
				Map.of("permissions", before), Map.of("permissions", after));

		log.info("Changed permissions on linkId={} from={} to={}", linkId, before, after);

		// A switched-in session keeps the authorities it was built with until its next switch or logout —
		// the mandate change lands on the NEXT switch. Documented in docs/flows/multi-profile-access-flow.md.
		return toDto(link, participantOf(link), false);
	}

	@Override
	@SneakyThrows
	public ProfileAccessDto setAccessActive(String userId, String linkId, boolean active) {

		var action = active ? AuditAction.PROFILE_ACCESS_RESTORED : AuditAction.PROFILE_ACCESS_SUSPENDED;

		requireFeatureEnabled(action, userId, Map.of("userId", userId, "linkId", linkId));

		var link = requireOwnedLink(userId, linkId, action);
		link.setActive(active);
		link = linkRepository.saveAndFlush(link);

		var participant = participantOf(link);

		auditEventPublisher.publishSuccess(action, AUDIT_RESOURCE_TYPE, link.getId(),
				Map.of("userId", link.getUserId(),
						"participantId", link.getParticipantId(),
						"profileName", participant == null ? "" : participant.getName(),
						"active", active));

		log.info("Set linkId={} active={}", linkId, active);

		return toDto(link, participant, false);
	}

	@Override
	@SneakyThrows
	public void revokeAccess(String userId, String linkId) {

		requireFeatureEnabled(AuditAction.PROFILE_ACCESS_REMOVED, userId, Map.of("userId", userId, "linkId", linkId));

		var link = requireOwnedLink(userId, linkId, AuditAction.PROFILE_ACCESS_REMOVED);
		var participant = participantOf(link);

		// Audit BEFORE the row leaves the live set: read the permissions while they are still attached.
		auditEventPublisher.publishSuccess(AuditAction.PROFILE_ACCESS_REMOVED, AUDIT_RESOURCE_TYPE, link.getId(),
				Map.of("userId", link.getUserId(),
						"participantId", link.getParticipantId(),
						"profileName", participant == null ? "" : participant.getName(),
						"permissions", permissionNames(link.getPermissions())));

		// Soft delete (house pattern): @Where hides the row, the partial unique index ignores it, and the
		// same profile can be re-linked later without colliding with the access that used to exist.
		link.setDeleted(LocalDateTime.now());
		linkRepository.saveAndFlush(link);

		log.info("Unlinked linkId={} userId={} participantId={}",
				linkId, link.getUserId(), link.getParticipantId());
	}

	@Override
	@Transactional(readOnly = true)
	public List<ProfileAccessDto> getProfileAccess(String userId) {

		return profiles(userId, linkRepository.findAllByUserId(userId));
	}

	@Override
	@Transactional(readOnly = true)
	public List<ProfileAccessDto> getSwitchableProfiles(String userId) {

		return profiles(userId, linkRepository.findAllByUserIdAndActiveTrue(userId));
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<UserProfileAccess> findActiveAccess(String userId, String participantId) {

		return linkRepository.findFirstByUserIdAndParticipantId(userId, participantId)
				.filter(UserProfileAccess::isActive);
	}

	@Override
	@Transactional(readOnly = true)
	public List<DuplicateUserDto> findPossibleDuplicateUsers(String userId, String targetParticipantId) {

		var user = userRepository.findById(userId).orElse(null);

		if (user == null) {
			return List.of();
		}

		return userRepository.findAllByParticipantId(targetParticipantId).stream()
				.filter(candidate -> !Objects.equals(candidate.getId(), userId))
				.map(candidate -> {
					boolean sameEmail = hasTextAndEquals(candidate.getEmail(), user.getEmail());
					boolean sameMsisdn = hasTextAndEquals(candidate.getMsisdn(), user.getMsisdn());

					if (!sameEmail && !sameMsisdn) {
						return null;
					}

					return DuplicateUserDto.builder()
							.userId(candidate.getId())
							.fullName(ServiceUtils.displayName(candidate))
							.email(candidate.getEmail())
							.msisdn(candidate.getMsisdn())
							.matchedOnEmail(sameEmail)
							.matchedOnMsisdn(sameMsisdn)
							.active(candidate.isActive())
							.build();
				})
				.filter(Objects::nonNull)
				.toList();
	}

	@Override
	@Transactional(readOnly = true)
	public List<LinkableProfileDto> getLinkableProfiles(String userId) {

		var user = userRepository.findById(userId).orElse(null);

		if (user == null) {
			return List.of();
		}

		// Everything already spoken for: the default profile, plus every live link (a SUSPENDED link still
		// occupies the pair, so offering it again would only produce a "restore the existing link" error).
		var taken = new HashSet<String>();
		taken.add(user.getParticipantId());
		linkRepository.findAllByUserId(userId).forEach(link -> taken.add(link.getParticipantId()));

		return participantService.getParticipants().stream()
				.filter(Participant::isActive)
				.filter(p -> ParticipantType.BACK_OFFICE != p.getParticipantType())
				.filter(p -> !taken.contains(p.getId()))
				.map(p -> LinkableProfileDto.builder()
						.id(p.getId())
						.name(p.getName())
						.participantType(p.getParticipantType())
						.build())
				.sorted(Comparator.comparing(LinkableProfileDto::getName,
						Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)))
				.toList();
	}

	/**
	 * The My Profiles overview: the switchable profiles, each enriched with how many accounts it has and —
	 * only where the user may actually approve — how much work is waiting there.
	 *
	 * Kept separate from {@link #getSwitchableProfiles} on purpose: that one feeds the topbar switcher on
	 * EVERY client page and must stay two cheap reads. The counts below are for this one page.
	 *
	 * No balances. Balances meant a core-banking call per account, which is a network dependency this page
	 * does not need — and, being @Transactional itself, a failing one marked the shared transaction
	 * rollback-only and 500'd the whole page despite the per-account catch.
	 */
	@Override
	@Transactional(readOnly = true)
	public List<ProfileAccessDto> getProfileOverview(String userId) {

		return getSwitchableProfiles(userId).stream()
				.map(profile -> {
					profile.setAccountCount((int) clientAccountService.getNumberOfAccounts(profile.getParticipantId()));

					// Only for approvers. A view-only user cannot act on the queue, so a count would be noise —
					// and it would tell them how busy a profile is that they have no authority over.
					if (profile.isCanApprove()) {
						profile.setPendingApprovals(queuedActionRepository.countAllByClientIdAndStatusNotIn(
								profile.getParticipantId(), TERMINAL_ACTION_STATUSES));
					}

					return profile;
				})
				.toList();
	}

	// ----- internals -----

	/** Default profile first, then linked profiles by name — the order every screen renders them in. */
	private List<ProfileAccessDto> profiles(String userId, List<UserProfileAccess> links) {

		var user = userRepository.findById(userId).orElse(null);

		if (user == null) {
			return List.of();
		}

		var profiles = new ArrayList<ProfileAccessDto>();

		var home = participantService.get(user.getParticipantId()).orElse(null);

		if (home != null) {
			profiles.add(toDto(null, home, true, user.getPermissions()));
		}

		links.stream()
				.map(link -> {
					var participant = participantOf(link);
					// A participant that has been soft-deleted out from under a link would otherwise render as
					// a blank row the operator cannot explain. Drop it; the link itself stays in the trail.
					return participant == null ? null : toDto(link, participant, false);
				})
				.filter(Objects::nonNull)
				.sorted(Comparator.comparing(ProfileAccessDto::getParticipantName,
						Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)))
				.forEach(profiles::add);

		return profiles;
	}

	private ProfileAccessDto toDto(UserProfileAccess link, Participant participant, boolean home) {

		return toDto(link, participant, home, link == null ? Set.of() : link.getPermissions());
	}

	private ProfileAccessDto toDto(UserProfileAccess link, Participant participant, boolean home,
	                             Set<Permission> permissions) {

		var suffixes = permissionSuffixes(permissions);

		return ProfileAccessDto.builder()
				.linkId(link == null ? null : link.getId())
				.participantId(participant.getId())
				.participantName(participant.getName())
				.participantType(participant.getParticipantType())
				.home(home)
				// The default membership cannot be suspended — it is the user's own account, governed by
				// User.active, not by this table.
				.active(home || link.isActive())
				.permissions(suffixes)
				.canApprove(suffixes.contains(APPROVE_TRANSACTION))
				.linkedBy(link == null ? null : link.getLinkedBy())
				.linkedByName(link == null ? null : displayNameOf(link.getLinkedBy()))
				.linked(link == null ? null : link.getCreated())
				.build();
	}

	/** The operator who granted the access, by name. A raw user id in a "Linked by" column tells nobody anything. */
	private String displayNameOf(String userId) {

		if (userId == null) {
			return null;
		}

		return userRepository.findById(userId).map(ServiceUtils::displayName).orElse(null);
	}

	private Participant participantOf(UserProfileAccess link) {

		return participantService.get(link.getParticipantId()).orElse(null);
	}

	/**
	 * OFF must refuse the operation, not merely hide the button — the endpoints are reachable by hand.
	 * Multi-profile is a client feature governed by the target user's HOME company type (back office grants
	 * links on that client's behalf). A missing user is reported as "not found" by requireClientUser right
	 * after, so only refuse here for a real client whose type has the feature off — keeps the message true.
	 */
	private void requireFeatureEnabled(AuditAction action, String userId, Map<String, Object> details)
			throws ValidationException {

		var participantId = userRepository.findById(userId).map(User::getParticipantId).orElse(null);
		if (participantId != null
				&& !clientFeatureService.isEnabled(ClientFeature.MULTI_PROFILE_ACCESS, participantId)) {
			throw denied(action, "Multi-profile access is not enabled", details);
		}
	}

	private User requireClientUser(String userId, AuditAction action) throws ValidationException {

		var user = userRepository.findById(userId)
				.orElseThrow(() -> denied(action, "User not found", Map.of("userId", userId)));

		var participant = participantService.get(user.getParticipantId()).orElse(null);

		// Back office staff are governed by roles and have no client mandate to carry to another profile.
		// Linking one would hand a member of staff a client session — refuse it loudly.
		if (participant == null || ParticipantType.BACK_OFFICE == participant.getParticipantType()) {
			throw denied(action, "Only client users can be granted access to additional profiles",
					Map.of("userId", userId));
		}

		return user;
	}

	private Participant requireLinkableParticipant(String participantId, AuditAction action, String userId)
			throws ValidationException {

		var participant = participantService.get(participantId)
				.orElseThrow(() -> denied(action, "Profile not found",
						Map.of("userId", userId, "participantId", participantId)));

		// Any ParticipantType is linkable EXCEPT back office — an individual's own profile is a legitimate
		// target (a business owner's personal profile beside their profiles), a staff participant is not.
		if (ParticipantType.BACK_OFFICE == participant.getParticipantType()) {
			throw denied(action, "Back office participants cannot be linked",
					Map.of("userId", userId, "participantId", participantId));
		}

		if (!participant.isActive()) {
			throw denied(action, "Profile is not active",
					Map.of("userId", userId, "participantId", participantId));
		}

		return participant;
	}

	/**
	 * The access row {@code linkId} — but ONLY if it belongs to {@code userId}.
	 *
	 * The request path names the user whose access is being changed; without this check that name is
	 * decoration. A stale, mistyped or replayed linkId would otherwise rewrite a DIFFERENT person's mandate
	 * — their authority to move money — and return 200 while the operator looks at someone else's page.
	 * Refusing on mismatch rather than 404-ing is deliberate: it is a DENIED worth recording.
	 */
	private UserProfileAccess requireOwnedLink(String userId, String linkId, AuditAction action)
			throws ValidationException {

		var link = linkRepository.findById(linkId)
				.orElseThrow(() -> denied(action, "Profile access not found",
						Map.of("userId", userId, "linkId", linkId)));

		if (!Objects.equals(link.getUserId(), userId)) {
			throw denied(action, "Profile access does not belong to this user",
					Map.of("userId", userId, "linkId", linkId, "ownerUserId", link.getUserId()));
		}

		return link;
	}

	/**
	 * Records the refusal, then hands back the exception for the caller to throw. A DENIED is published
	 * immediately rather than on commit, precisely because the rollback is coming — a refusal that vanishes
	 * with its own transaction is the one record you most wanted.
	 */
	private ValidationException denied(AuditAction action, String reason, Map<String, Object> details) {

		auditEventPublisher.publishDenied(action, reason, details);
		return new ValidationException(reason);
	}

	private Map<String, Object> linkDetails(User user, Participant participant, Set<Permission> permissions) {

		var details = new LinkedHashMap<String, Object>();
		details.put("userId", user.getId());
		details.put("userName", ServiceUtils.displayName(user));
		details.put("homeParticipantId", user.getParticipantId());
		details.put("participantId", participant.getId());
		details.put("profileName", participant.getName());
		details.put("profileType", participant.getParticipantType());
		details.put("permissions", permissionNames(permissions));
		return details;
	}

	private String permissionNames(Set<Permission> permissions) {

		if (permissions == null || permissions.isEmpty()) {
			return "";
		}

		var joiner = new StringJoiner(", ");
		permissions.stream().map(p -> p.getName().name()).sorted().forEach(joiner::add);
		return joiner.toString();
	}

	/** The screens speak in suffixes (ACCOUNT_BALANCE); only the database speaks in ROLE_CLIENT_*. */
	private List<String> permissionSuffixes(Set<Permission> permissions) {

		if (permissions == null) {
			return List.of();
		}

		return permissions.stream()
				.map(p -> p.getName().name())
				.filter(name -> name.startsWith("ROLE_CLIENT_"))
				.map(name -> name.replace("ROLE_CLIENT_", ""))
				.sorted()
				.collect(Collectors.toList());
	}

	private boolean hasTextAndEquals(String a, String b) {

		return a != null && !a.isBlank() && a.equalsIgnoreCase(b);
	}
}
