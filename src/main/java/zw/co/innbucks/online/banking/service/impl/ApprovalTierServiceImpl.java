package zw.co.innbucks.online.banking.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.transaction.Transactional;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.dto.ApprovalTierDto;
import zw.co.innbucks.online.banking.domain.dto.ApprovalTierLimitDto;
import zw.co.innbucks.online.banking.domain.dto.TierContextDto;
import zw.co.innbucks.online.banking.domain.enums.ApprovalState;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.mapper.ApprovalTierMapper;
import zw.co.innbucks.online.banking.domain.model.ApprovalTier;
import zw.co.innbucks.online.banking.domain.model.ApprovalTierAuditLog;
import zw.co.innbucks.online.banking.domain.model.ApprovalTierLimit;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.repository.ApprovalTierAuditLogRepository;
import zw.co.innbucks.online.banking.repository.ApprovalTierRepository;
import zw.co.innbucks.online.banking.service.ApprovalTierService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.util.ServiceUtils;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

@Slf4j
@Service
@Transactional
public class ApprovalTierServiceImpl extends AbstractJpaCrudService<ApprovalTier>
		implements ApprovalTierService {

	private static final int MAX_TIERS = 5;

	final ApprovalTierRepository           repository;
	final ApprovalTierAuditLogRepository   auditLogRepository;
	final ApprovalTierMapper               tierMapper;
	final ObjectMapper                     objectMapper;
	final SystemSettingService             systemSettingService;
	final UserService                      userService;

	public ApprovalTierServiceImpl(ApprovalTierRepository repository,
	                               ApprovalTierAuditLogRepository auditLogRepository,
	                               ApprovalTierMapper tierMapper,
	                               ObjectMapper objectMapper,
	                               SystemSettingService systemSettingService,
	                               UserService userService) {
		this.repository = repository;
		this.auditLogRepository = auditLogRepository;
		this.tierMapper = tierMapper;
		this.objectMapper = objectMapper;
		this.systemSettingService = systemSettingService;
		this.userService = userService;
	}

	@Override
	public JpaCrudRepository<ApprovalTier> getRepository() {
		return repository;
	}

	@Override
	public List<ApprovalTier> getTiers(String participantId) {
		return repository.findAllByParticipantIdOrderByTierLevelAsc(participantId);
	}

	@Override
	@SneakyThrows
	public List<ApprovalTier> saveTiers(String participantId, List<ApprovalTierDto> tiers) {

		validateTiers(participantId, tiers);

		List<ApprovalTier> existing = repository.findAllByParticipantIdOrderByTierLevelAsc(participantId);
		String previousConfigJson = serializeTiers(existing);

		// Snapshot pre-mutation state so the diff sees the original values — the upsert loop
		// below mutates the same managed entities that `existing` holds.
		List<TierSnapshot> beforeSnapshots = existing.stream().map(TierSnapshot::from).toList();

		Map<String, ApprovalTier> existingById = new HashMap<>();
		existing.forEach(t -> existingById.put(t.getId(), t));

		// Resolve ALL member ids BEFORE mutating anything: resolution fails loud on unknown ids
		// (checked ValidationException, which jakarta @Transactional COMMITS), so a failure
		// halfway through the upsert loop would otherwise persist a partial configuration.
		// Keyed by tierLevel — validateTiers guarantees levels are unique (sequential 1..N).
		Map<Integer, Set<User>> membersByLevel = new HashMap<>();
		for (ApprovalTierDto dto : tiers) {
			membersByLevel.put(dto.getTierLevel(), resolveMembers(participantId, dto.getMemberIds()));
		}

		// Soft-delete tiers absent from the incoming request
		Set<String> incomingIds = new HashSet<>();
		tiers.stream()
				.map(ApprovalTierDto::getId)
				.filter(Objects::nonNull)
				.forEach(incomingIds::add);

		LocalDateTime now = LocalDateTime.now();
		existing.stream()
				.filter(t -> !incomingIds.contains(t.getId()))
				.forEach(t -> {
					t.setDeleted(now);
					post(t);
				});

		// Upsert each incoming tier
		List<ApprovalTier> saved = new ArrayList<>();
		for (ApprovalTierDto dto : tiers) {
			ApprovalTier tier = (dto.getId() != null && existingById.containsKey(dto.getId()))
					? existingById.get(dto.getId())
					: ApprovalTier.builder().participantId(participantId).build();

			tier.setName(dto.getName());
			tier.setTierLevel(dto.getTierLevel());
			tier.setRequiredApprovals(dto.getRequiredApprovals());
			tier.setMembers(membersByLevel.get(dto.getTierLevel()));
			rebuildLimits(tier, dto.getLimits());

			saved.add(post(tier));
		}

		String diffSummary = buildDiffSummary(beforeSnapshots, saved);
		writeAuditLog(participantId, previousConfigJson, saved, diffSummary);
		return saved;
	}

	// Immutable snapshot of a tier's diff-relevant fields, taken before the upsert loop mutates
	// the managed entities. Compared with the freshly saved list to produce diff lines.
	private record TierSnapshot(int tierLevel, String name, int requiredApprovals,
	                            Map<String, String> memberIdToName,
	                            Map<Currency, BigDecimal> limits) {
		static TierSnapshot from(ApprovalTier t) {
			Map<String, String> members = new HashMap<>();
			if (t.getMembers() != null) {
				t.getMembers().forEach(m -> members.put(m.getId(), ServiceUtils.displayName(m)));
			}
			Map<Currency, BigDecimal> lim = new HashMap<>();
			if (t.getLimits() != null) {
				t.getLimits().forEach(l -> lim.put(l.getCurrency(), l.getMaxAmount()));
			}
			return new TierSnapshot(t.getTierLevel(), t.getName(), t.getRequiredApprovals(), members, lim);
		}
	}


	// Compute a human-readable diff between the pre-save snapshots and the freshly saved tiers.
	// Lines like "Renamed Tier 1: Ops -> Operations", "Added Peter Banda to Tier 2", "USD limit
	// on Tier 1: 5000 -> 10000". First-save uses a dedicated "Initial configuration" line.
	private String buildDiffSummary(List<TierSnapshot> before, List<ApprovalTier> after) {

		if (before == null || before.isEmpty()) {
			return "Initial configuration: " + after.size() + " tier(s) created";
		}

		List<String> lines = new ArrayList<>();
		Map<Integer, TierSnapshot> beforeByLevel = new HashMap<>();
		before.forEach(t -> beforeByLevel.put(t.tierLevel(), t));
		Map<Integer, ApprovalTier> afterByLevel = new HashMap<>();
		after.forEach(t -> afterByLevel.put(t.getTierLevel(), t));

		Set<Integer> allLevels = new TreeSet<>();
		allLevels.addAll(beforeByLevel.keySet());
		allLevels.addAll(afterByLevel.keySet());

		for (Integer level : allLevels) {
			TierSnapshot b = beforeByLevel.get(level);
			ApprovalTier a = afterByLevel.get(level);

			if (b == null) {
				lines.add("Added Level " + level + " (" + a.getName() + ")");
				continue;
			}
			if (a == null) {
				lines.add("Removed Level " + level + " (" + b.name() + ")");
				continue;
			}

			if (!Objects.equals(b.name(), a.getName())) {
				lines.add("Renamed Level " + level + ": '" + b.name() + "' -> '" + a.getName() + "'");
			}
			if (b.requiredApprovals() != a.getRequiredApprovals()) {
				lines.add("Level " + level + " approvals required: "
						+ b.requiredApprovals() + " -> " + a.getRequiredApprovals());
			}
			diffMembers(level, b.memberIdToName(), a, lines);
			diffLimits(level, b.limits(), a, lines);
		}
		return String.join("; ", lines);
	}

	private void diffMembers(int level, Map<String, String> beforeIdToName,
	                         ApprovalTier a, List<String> out) {
		Map<String, String> afterIdToName = a.getMembers() == null ? new HashMap<>()
				: a.getMembers().stream().collect(Collectors.toMap(User::getId, ServiceUtils::displayName, (x, y) -> x));

		afterIdToName.forEach((id, name) -> {
			if (!beforeIdToName.containsKey(id)) out.add("Added " + name + " to Level " + level);
		});
		beforeIdToName.forEach((id, name) -> {
			if (!afterIdToName.containsKey(id)) out.add("Removed " + name + " from Level " + level);
		});
	}

	private void diffLimits(int level, Map<Currency, BigDecimal> bMap,
	                        ApprovalTier a, List<String> out) {
		Map<Currency, BigDecimal> aMap = new HashMap<>();
		if (a.getLimits() != null) a.getLimits().forEach(l -> aMap.put(l.getCurrency(), l.getMaxAmount()));
		Set<Currency> ccys = new TreeSet<>();
		ccys.addAll(bMap.keySet());
		ccys.addAll(aMap.keySet());
		for (Currency c : ccys) {
			BigDecimal bv = bMap.get(c);
			BigDecimal av = aMap.get(c);
			if (bv == null && av != null) {
				out.add("Added " + c + " limit on Level " + level + ": " + av.toPlainString());
			} else if (bv != null && av == null) {
				out.add("Removed " + c + " limit on Level " + level);
			} else if (bv != null && bv.compareTo(av) != 0) {
				out.add(c + " limit on Level " + level + ": " + bv.toPlainString() + " -> " + av.toPlainString());
			}
		}
	}

	@Override
	public int determineRequiredTier(String participantId, BigDecimal amount, Currency currency) {

		return determineRequiredTier(getTiers(participantId), amount, currency);
	}

	@Override
	@SneakyThrows
	public int determineRequiredTier(List<ApprovalTier> tiers, BigDecimal amount, Currency currency) {

		Objects.requireNonNull(currency, "Currency is required to determine tier");
		BigDecimal effectiveAmount = amount == null ? BigDecimal.ZERO : amount;

		if (tiers.isEmpty()) {
			throw new ValidationException("Approval tiers not configured for this client");
		}

		ApprovalTier highest = tiers.get(tiers.size() - 1);
		for (ApprovalTier tier : tiers) {
			Optional<BigDecimal> max = limitFor(tier, currency);
			if (max.isEmpty()) {
				throw new ValidationException(
						"Approval tiers not configured for currency: " + currency);
			}
			if (effectiveAmount.compareTo(max.get()) <= 0) {
				return tier.getTierLevel();
			}
		}

		// Amount exceeds the highest tier's cap — reject. The highest tier is the absolute
		// ceiling; widening it is an admin action, not a runtime fallback.
		BigDecimal highestMax = limitFor(highest, currency).orElseThrow();
		throw new ValidationException(String.format(
				"Amount %s %s exceeds the highest approval level limit of %s %s",
				currency, effectiveAmount.toPlainString(), currency, highestMax.toPlainString()));
	}

	@Override
	public boolean isEligibleApprover(String participantId, String userId, int requiredLevel) {
		// Authority threshold: level AT OR ABOVE the required level qualifies — a senior
		// approver's signature covers any lower level's requirement (delegation-of-authority
		// semantics; the model big corporates and NGOs use).
		Integer level = authorityLevelOf(participantId, userId);
		return level != null && level >= requiredLevel;
	}

	@Override
	public Integer authorityLevelOf(String participantId, String userId) {
		// One level per user is enforced at save time; max() is defensive for configs saved
		// before that rule — the user's authority is their highest level either way.
		return memberTierLevels(participantId, userId).stream()
				.max(Integer::compareTo)
				.orElse(null);
	}

	@Override
	public int getRequiredApprovals(String participantId, int tierLevel) {
		// Fail CLOSED. Defaulting to 0 would auto-satisfy the quorum check ("approved >= 0")
		// and complete an approval with zero votes whenever the tier row is missing (legacy
		// action without a snapshot whose tier was deleted since). RUNTIME exception on
		// purpose: jakarta @Transactional does not roll back checked exceptions, and by the
		// time this fallback runs the approval event is already persisted — a committed
		// half-approval must not survive a refused decision.
		return repository.findFirstByParticipantIdAndTierLevel(participantId, tierLevel)
				.map(ApprovalTier::getRequiredApprovals)
				.orElseThrow(() -> new IllegalStateException(String.format(
						"Approval quorum for tier %d is not configured for participant %s — refusing to approve",
						tierLevel, participantId)));
	}

	@Override
	public Map<Integer, Integer> captureQuorumSnapshot(String participantId, int requiredTier) {
		return captureQuorumSnapshot(getTiers(participantId), requiredTier);
	}

	@Override
	public Map<Integer, Integer> captureQuorumSnapshot(List<ApprovalTier> tiers, int requiredTier) {
		Map<Integer, Integer> snapshot = new HashMap<>();
		tiers.stream()
				.filter(t -> t.getTierLevel() <= requiredTier)
				.forEach(t -> snapshot.put(t.getTierLevel(), t.getRequiredApprovals()));
		return snapshot;
	}

	// Sorted authority levels the user belongs to — exactly one after the one-level-per-user
	// rule; defensive list for configs saved before it.
	private List<Integer> memberTierLevels(String participantId, String userId) {
		if (userId == null) return List.of();
		return getTiers(participantId).stream()
				.filter(t -> t.getMembers() != null && t.getMembers().stream()
						.anyMatch(u -> userId.equalsIgnoreCase(u.getId())))
				.map(ApprovalTier::getTierLevel)
				.sorted()
				.toList();
	}

	// ---------------- tier context for client UI ----------------

	@Override
	public TierContextDto getTierContext(QueuedAction queuedAction, String currentUserId) {

		if (queuedAction == null || AuthType.TIERED != queuedAction.getAuthType()
				|| queuedAction.getRequiredTier() == null) {
			return null;
		}

		int requiredLevel = queuedAction.getRequiredTier();
		List<ApprovalTier> tiers = getTiers(queuedAction.getClientId());
		boolean exposeNames = systemSettingService.isShowApproverNamesToInitiator();

		String requiredLevelName = tiers.stream()
				.filter(t -> t.getTierLevel() == requiredLevel)
				.map(ApprovalTier::getName)
				.findFirst()
				.orElse("Level " + requiredLevel);

		// Quorum from the action's creation-time snapshot first (the binding policy); live
		// config as a display-only fallback — this method renders progress, never decides it.
		Map<Integer, Integer> snapshot = queuedAction.getTierQuorumSnapshot();
		int requiredApprovals = (snapshot != null && snapshot.get(requiredLevel) != null)
				? snapshot.get(requiredLevel)
				: tiers.stream()
						.filter(t -> t.getTierLevel() == requiredLevel)
						.map(ApprovalTier::getRequiredApprovals)
						.findFirst()
						.orElse(0);

		// Qualifying pool: members of every level AT OR ABOVE the required one. Levels are
		// disjoint (one level per user), so a flat collect is the distinct pool.
		List<TierContextDto.TierMember> qualifying = new ArrayList<>();
		for (ApprovalTier tier : tiers) {
			if (tier.getTierLevel() < requiredLevel || tier.getMembers() == null) {
				continue;
			}
			for (User member : tier.getMembers()) {
				qualifying.add(TierContextDto.TierMember.builder()
						.name(memberDisplayName(member))
						.authorityLevel(tier.getTierLevel())
						.levelName(tier.getName())
						.status(memberStatusOnAction(queuedAction, member.getId()))
						.build());
			}
		}

		List<TierContextDto.TierEvent> events = queuedAction.getActionEvents().stream()
				.filter(e -> e.getStatus() != null)
				.map(e -> TierContextDto.TierEvent.builder()
						.authorityLevel(e.getTierLevel())   // null for back-office actors
						.actorName(displayName(e.getCreatedBy()))
						.status(e.getStatus().name())
						.timestamp(e.getCreated())
						.build())
				.toList();

		// Only a COMPLETED decision locks the user out — a poison APPROVED/state=null event (refused
		// 2FA that committed) must NOT hide the approve button the server still honours. Mirrors
		// findUserPriorEvent / countCompletedApprovals via the shared entity helper.
		// Only a COMPLETED decision locks the user out — a poison APPROVED/state=null event (refused
		// 2FA that committed) must NOT hide the approve button the server still honours. Mirrors
		// findUserPriorEvent / countCompletedApprovals via the shared entity helper.
		boolean alreadyActed = queuedAction.hasCompletedDecisionBy(currentUserId);
		boolean canApprove = currentUserId != null
				&& !currentUserId.equalsIgnoreCase(queuedAction.getCreatedBy())
				&& !alreadyActed
				&& isEligibleApprover(queuedAction.getClientId(), currentUserId, requiredLevel);

		return TierContextDto.builder()
				.requiredLevel(requiredLevel)
				.requiredLevelName(requiredLevelName)
				.requiredApprovals(requiredApprovals)
				.approvedCount(queuedAction.countCompletedApprovals())
				.qualifyingApproverCount(qualifying.size())
				.qualifyingApprovers(exposeNames ? qualifying : null)
				.events(events)
				.currentUserCanApprove(canApprove)
				.build();
	}

	private static String memberDisplayName(User u) {
		return ((u.getFirstName() == null ? "" : u.getFirstName()) + " "
				+ (u.getLastName() == null ? "" : u.getLastName())).trim();
	}

	// This member's state on the action, matched by user id: APPROVED / REJECTED if they have
	// an event, else PENDING. Id-based so same-name users aren't conflated.
	private static String memberStatusOnAction(QueuedAction action, String userId) {
		// COMPLETED-only: a poison APPROVED/state=null event must not mislabel the member as
		// APPROVED in the qualifying-approvers panel — they have not actually acted yet.
		return action.findCompletedDecisionBy(userId)
				.map(e -> e.getStatus().name())
				.orElse("PENDING");
	}

	private String displayName(String userId) {
		if (userId == null) return null;
		return userService.get(userId)
				.map(u -> ((u.getFirstName() == null ? "" : u.getFirstName()) + " "
						+ (u.getLastName() == null ? "" : u.getLastName())).trim())
				.orElse(userId);
	}

	// ---------------- validation ----------------

	@Override
	@SneakyThrows
	public void validateTiers(String participantId, List<ApprovalTierDto> tiers) {

		if (CollectionUtils.isEmpty(tiers)) {
			throw new ValidationException("At least one approval tier is required");
		}
		if (tiers.size() > MAX_TIERS) {
			throw new ValidationException("Approval tier configuration cannot exceed " + MAX_TIERS + " tiers");
		}

		List<ApprovalTierDto> ordered = new ArrayList<>(tiers);
		ordered.sort(Comparator.comparingInt(ApprovalTierDto::getTierLevel));

		for (int i = 0; i < ordered.size(); i++) {
			if (ordered.get(i).getTierLevel() != i + 1) {
				throw new ValidationException("Approval levels must be sequential starting from 1");
			}
		}

		for (ApprovalTierDto dto : ordered) {
			if (dto.getRequiredApprovals() < 1) {
				throw new ValidationException(
						"Level " + dto.getTierLevel() + " must require at least 1 approval");
			}
		}

		// One authority level per user. Overlapping memberships are what made quorum
		// satisfaction order-dependent (a shared member's single vote could starve the level
		// that needed them); disjoint levels remove the problem by construction, and they match
		// the delegation-of-authority matrices the model is based on.
		Map<String, Integer> levelByUser = new HashMap<>();
		for (ApprovalTierDto dto : ordered) {
			if (dto.getMemberIds() == null) continue;
			for (String memberId : dto.getMemberIds()) {
				Integer existing = levelByUser.put(memberId, dto.getTierLevel());
				if (existing != null && !existing.equals(dto.getTierLevel())) {
					throw new ValidationException(String.format(
							"Each user can hold only one approval level — a selected approver "
									+ "appears on level %d and level %d", existing, dto.getTierLevel()));
				}
			}
		}

		// Quorum satisfiability: approvals for level L come from users AT OR ABOVE L, so each
		// level's quorum must fit within that cumulative pool. The top level has no one above
		// it, so this also guarantees required <= own members there.
		for (ApprovalTierDto dto : ordered) {
			int level = dto.getTierLevel();
			Set<String> pool = new HashSet<>();
			ordered.stream()
					.filter(t -> t.getTierLevel() >= level && t.getMemberIds() != null)
					.forEach(t -> pool.addAll(t.getMemberIds()));
			if (dto.getRequiredApprovals() > pool.size()) {
				throw new ValidationException(String.format(
						"Level %d requires %d approvals but only %d user(s) hold level %d or higher",
						level, dto.getRequiredApprovals(), pool.size(), level));
			}
		}

		Set<Currency> firstCurrencies = currencies(ordered.get(0));
		for (ApprovalTierDto dto : ordered) {
			if (!currencies(dto).equals(firstCurrencies)) {
				throw new ValidationException(
						"All tiers must define limits for the same set of currencies");
			}
		}

		for (Currency c : firstCurrencies) {
			BigDecimal previous = null;
			for (ApprovalTierDto dto : ordered) {
				BigDecimal max = dto.getLimits().stream()
						.filter(l -> l.getCurrency() == c)
						.map(ApprovalTierLimitDto::getMaxAmount)
						.findFirst()
						.orElseThrow(() -> new ValidationException(
								"Level " + dto.getTierLevel() + " missing limit for " + c));
				if (max.signum() <= 0) {
					throw new ValidationException("Limit amounts must be greater than zero");
				}
				if (previous != null && max.compareTo(previous) <= 0) {
					throw new ValidationException(String.format(
							"Level %d limit for %s must be greater than the previous level",
							dto.getTierLevel(), c));
				}
				previous = max;
			}
		}
	}

	// ---------------- helpers ----------------

	@SneakyThrows
	private Set<User> resolveMembers(String participantId, List<String> memberIds) {
		if (memberIds == null) return new HashSet<>();
		Set<User> users = new HashSet<>();
		for (String userId : memberIds) {
			// A tier member is "someone who may approve at this client" — which, since multi-profile access,
			// includes a user reaching this client through active profile access, not only its own users.
			// Resolving through getClientUser (native members only) made a linked approver unaddable to any
			// tier, so authorityLevelOf returned null, so isEligibleApprover refused them — while approver
			// discovery went on emailing them. Notified, then refused.
			//
			// Fail loud on an unknown / ineligible user id. Silently skipping persists FEWER members than
			// validateTiers approved against — a tier could then have fewer eligible approvers than its
			// quorum and every action routed there would stall.
			users.add(userService.getProfileMember(participantId, userId)
					.orElseThrow(() -> new ValidationException(String.format(
							"Approver with id %s cannot act at this client", userId))));
		}
		return users;
	}

	private void rebuildLimits(ApprovalTier tier, List<ApprovalTierLimitDto> dtos) {

		if (tier.getLimits() == null) {
			tier.setLimits(new HashSet<>());
		}
		tier.getLimits().clear();

		if (dtos == null) return;

		for (ApprovalTierLimitDto dto : dtos) {
			ApprovalTierLimit limit = ApprovalTierLimit.builder()
					.approvalTier(tier)
					.currency(dto.getCurrency())
					.maxAmount(dto.getMaxAmount())
					.build();
			tier.getLimits().add(limit);
		}
	}

	private Optional<BigDecimal> limitFor(ApprovalTier tier, Currency currency) {

		if (tier.getLimits() == null) return Optional.empty();
		return tier.getLimits().stream()
				.filter(l -> l.getCurrency() == currency)
				.map(ApprovalTierLimit::getMaxAmount)
				.findFirst();
	}

	private Set<Currency> currencies(ApprovalTierDto dto) {
		if (dto.getLimits() == null) return Set.of();
		Set<Currency> set = new HashSet<>();
		dto.getLimits().forEach(l -> set.add(l.getCurrency()));
		return set;
	}

	private String serializeTiers(List<ApprovalTier> tiers) {
		try {
			return objectMapper.writeValueAsString(
					tiers.stream().map(tierMapper::mapFromDomain).toList());
		} catch (JsonProcessingException ex) {
			log.warn("Failed to serialise prior tier config for audit log", ex);
			return null;
		}
	}

	private void writeAuditLog(String participantId, String previousConfigJson,
	                           List<ApprovalTier> saved, String diffSummary) {

		String newConfigJson = serializeTiers(saved);

		ApprovalTierAuditLog logEntry = ApprovalTierAuditLog.builder()
				.participantId(participantId)
				.actorUserId(WebUtil.getUserId())
				.previousConfigJson(previousConfigJson)
				.newConfigJson(newConfigJson)
				.diffSummary(diffSummary)
				.ipAddress(safeIp())
				.userAgent(safeUserAgent())
				.build();
		auditLogRepository.saveAndFlush(logEntry);
	}

	private static String safeIp() {
		try { return WebUtil.getClientIpAddress(); } catch (Exception ignored) { return null; }
	}

	private static String safeUserAgent() {
		try { return abbreviate(WebUtil.getUserAgent(), 512); } catch (Exception ignored) { return null; }
	}

	private static String abbreviate(String value, int max) {
		if (value == null) return null;
		return value.length() <= max ? value : value.substring(0, max);
	}
}
