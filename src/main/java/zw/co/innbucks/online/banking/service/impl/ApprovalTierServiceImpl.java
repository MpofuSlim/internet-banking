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
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.ApprovalTierDto;
import zw.co.innbucks.online.banking.domain.dto.ApprovalTierLimitDto;
import zw.co.innbucks.online.banking.domain.dto.TierContextDto;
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
	final ServiceConfig                    serviceConfig;
	final UserService                      userService;

	public ApprovalTierServiceImpl(ApprovalTierRepository repository,
	                               ApprovalTierAuditLogRepository auditLogRepository,
	                               ApprovalTierMapper tierMapper,
	                               ObjectMapper objectMapper,
	                               ServiceConfig serviceConfig,
	                               UserService userService) {
		this.repository = repository;
		this.auditLogRepository = auditLogRepository;
		this.tierMapper = tierMapper;
		this.objectMapper = objectMapper;
		this.serviceConfig = serviceConfig;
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
			tier.setMembers(resolveMembers(participantId, dto.getMemberIds()));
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
				lines.add("Added Tier " + level + " (" + a.getName() + ")");
				continue;
			}
			if (a == null) {
				lines.add("Removed Tier " + level + " (" + b.name() + ")");
				continue;
			}

			if (!Objects.equals(b.name(), a.getName())) {
				lines.add("Renamed Tier " + level + ": '" + b.name() + "' -> '" + a.getName() + "'");
			}
			if (b.requiredApprovals() != a.getRequiredApprovals()) {
				lines.add("Tier " + level + " approvals required: "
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
			if (!beforeIdToName.containsKey(id)) out.add("Added " + name + " to Tier " + level);
		});
		beforeIdToName.forEach((id, name) -> {
			if (!afterIdToName.containsKey(id)) out.add("Removed " + name + " from Tier " + level);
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
				out.add("Added " + c + " limit on Tier " + level + ": " + av.toPlainString());
			} else if (bv != null && av == null) {
				out.add("Removed " + c + " limit on Tier " + level);
			} else if (bv != null && bv.compareTo(av) != 0) {
				out.add(c + " limit on Tier " + level + ": " + bv.toPlainString() + " -> " + av.toPlainString());
			}
		}
	}

	@Override
	@SneakyThrows
	public int determineRequiredTier(String participantId, BigDecimal amount, Currency currency) {

		Objects.requireNonNull(currency, "Currency is required to determine tier");
		BigDecimal effectiveAmount = amount == null ? BigDecimal.ZERO : amount;

		List<ApprovalTier> tiers = getTiers(participantId);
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
				"Amount %s %s exceeds the highest approval tier limit of %s %s",
				currency, effectiveAmount.toPlainString(), currency, highestMax.toPlainString()));
	}

	@Override
	public boolean isEligibleApprover(String participantId, String userId, int tierLevel) {

		return repository.findFirstByParticipantIdAndTierLevel(participantId, tierLevel)
				.map(tier -> tier.getMembers() != null
						&& tier.getMembers().stream()
						.anyMatch(u -> u.getId().equals(userId)))
				.orElse(false);
	}

	@Override
	public int getRequiredApprovals(String participantId, int tierLevel) {
		return repository.findFirstByParticipantIdAndTierLevel(participantId, tierLevel)
				.map(ApprovalTier::getRequiredApprovals)
				.orElse(0);
	}

	@Override
	public Map<Integer, Integer> captureQuorumSnapshot(String participantId, int requiredTier) {
		Map<Integer, Integer> snapshot = new HashMap<>();
		getTiers(participantId).stream()
				.filter(t -> t.getTierLevel() <= requiredTier)
				.forEach(t -> snapshot.put(t.getTierLevel(), t.getRequiredApprovals()));
		return snapshot;
	}

	@Override
	public boolean isEligibleApproverForAnyTier(String participantId, String userId) {
		return resolveTierForApprover(participantId, userId) != null;
	}

	@Override
	public Integer resolveTierForApprover(String participantId, String userId) {
		if (userId == null) return null;
		return getTiers(participantId).stream()
				.filter(t -> t.getMembers() != null && t.getMembers().stream()
						.anyMatch(u -> userId.equalsIgnoreCase(u.getId())))
				.map(ApprovalTier::getTierLevel)
				.min(Integer::compareTo)
				.orElse(null);
	}

	@Override
	public List<String> getTierApproverEmails(String participantId, int tierLevel) {
		return repository.findFirstByParticipantIdAndTierLevel(participantId, tierLevel)
				.map(ApprovalTier::getMembers)
				.map(members -> members.stream()
						.map(User::getEmail)
						.filter(e -> e != null && !e.isBlank())
						.toList())
				.orElse(List.of());
	}

	@Override
	public boolean isParallelComplete(QueuedAction queuedAction) {
		if (queuedAction == null || queuedAction.getRequiredTier() == null) return false;
		int requiredTier = queuedAction.getRequiredTier();
		Map<Integer, Integer> quorum = queuedAction.getTierQuorumSnapshot();
		for (int level = 1; level <= requiredTier; level++) {
			// Quorum from the action's creation-time snapshot, not live config. Fall back to live
			// only for legacy actions created before snapshots existed (defensive — new actions
			// always carry one).
			int needed = (quorum != null && quorum.get(level) != null)
					? quorum.get(level)
					: getRequiredApprovals(queuedAction.getClientId(), level);
			final int currentLevel = level;
			long approvedAtLevel = queuedAction.getActionEvents().stream()
					.filter(e -> ApprovalStatus.APPROVED == e.getStatus())
					.filter(e -> Integer.valueOf(currentLevel).equals(e.getTierLevel()))
					.count();
			if (approvedAtLevel < needed) return false;
		}
		return true;
	}

	@Override
	public long countApprovedAtCurrentTier(QueuedAction queuedAction) {

		Integer currentTier = queuedAction.getCurrentTier();
		if (currentTier == null || queuedAction.getActionEvents() == null) {
			return 0;
		}
		return queuedAction.getActionEvents().stream()
				.filter(e -> ApprovalStatus.APPROVED == e.getStatus())
				.filter(e -> currentTier.equals(e.getTierLevel()))
				.count();
	}

	// ---------------- tier context for client UI ----------------

	@Override
	public TierContextDto getTierContext(QueuedAction queuedAction, String currentUserId) {

		if (queuedAction == null || AuthType.TIERED != queuedAction.getAuthType()) {
			return null;
		}

		List<ApprovalTier> tiers = getTiers(queuedAction.getClientId());
		Integer currentTier = queuedAction.getCurrentTier();
		Integer requiredTier = queuedAction.getRequiredTier();
		boolean exposeNames = serviceConfig.isShowApproverNamesToInitiator();

		List<TierContextDto.TierSlot> slots = new ArrayList<>();
		for (ApprovalTier tier : tiers) {
			if (requiredTier != null && tier.getTierLevel() > requiredTier) {
				continue;          // beyond what this action needs
			}
			long approvedAtTier = queuedAction.getActionEvents().stream()
					.filter(e -> ApprovalStatus.APPROVED == e.getStatus())
					.filter(e -> Integer.valueOf(tier.getTierLevel()).equals(e.getTierLevel()))
					.count();
			List<String> memberNames = null;
			List<TierContextDto.TierMember> members = null;
			int memberCount = tier.getMembers() == null ? 0 : tier.getMembers().size();
			if (exposeNames && tier.getMembers() != null) {
				int level = tier.getTierLevel();
				members = tier.getMembers().stream()
						.map(u -> TierContextDto.TierMember.builder()
								.name(memberDisplayName(u))
								.status(memberStatusOnAction(queuedAction, u.getId(), level))
								.build())
						.toList();
				memberNames = members.stream().map(TierContextDto.TierMember::getName).toList();
			}
			slots.add(TierContextDto.TierSlot.builder()
					.tierLevel(tier.getTierLevel())
					.name(tier.getName())
					.approverGroupName(tier.getName())   // legacy field, now mirrors tier name
					.requiredApprovals(tier.getRequiredApprovals())
					.memberCount(memberCount)
					.memberNames(memberNames)
					.members(members)
					.approvedCount(approvedAtTier)
					.build());
		}

		List<TierContextDto.TierEvent> events = queuedAction.getActionEvents().stream()
				.filter(e -> e.getTierLevel() != null && e.getStatus() != null)
				.map(e -> TierContextDto.TierEvent.builder()
						.tierLevel(e.getTierLevel())
						.actorName(displayName(e.getCreatedBy()))
						.status(e.getStatus().name())
						.timestamp(e.getCreated())
						.build())
				.toList();

		boolean alreadyActed = currentUserId != null
				&& queuedAction.getActionEvents().stream()
						.anyMatch(e -> currentUserId.equalsIgnoreCase(e.getCreatedBy()));
		boolean canApprove = currentUserId != null
				&& !currentUserId.equalsIgnoreCase(queuedAction.getCreatedBy())
				&& !alreadyActed
				&& (queuedAction.isParallelApproval()
						? isEligibleApproverForAnyTier(queuedAction.getClientId(), currentUserId)
						: (currentTier != null && isEligibleApprover(
								queuedAction.getClientId(), currentUserId, currentTier)));

		return TierContextDto.builder()
				.currentTier(currentTier)
				.requiredTier(requiredTier)
				.parallel(queuedAction.isParallelApproval())
				.tiers(slots)
				.events(events)
				.currentUserCanApprove(canApprove)
				.build();
	}

	private static String memberDisplayName(User u) {
		return ((u.getFirstName() == null ? "" : u.getFirstName()) + " "
				+ (u.getLastName() == null ? "" : u.getLastName())).trim();
	}

	// This member's state on the action, matched by user id at the given tier: APPROVED / REJECTED
	// if they have an event there, else PENDING. Id-based so same-name users aren't conflated.
	private static String memberStatusOnAction(QueuedAction action, String userId, int tierLevel) {
		if (userId == null || action.getActionEvents() == null) {
			return "PENDING";
		}
		return action.getActionEvents().stream()
				.filter(e -> e.getStatus() != null && e.getTierLevel() != null)
				.filter(e -> tierLevel == e.getTierLevel())
				.filter(e -> userId.equalsIgnoreCase(e.getCreatedBy()))
				.map(e -> e.getStatus().name())
				.findFirst()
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
				throw new ValidationException("Tier levels must be sequential starting from 1");
			}
		}

		for (ApprovalTierDto dto : ordered) {
			if (dto.getRequiredApprovals() < 1) {
				throw new ValidationException(
						"Tier " + dto.getTierLevel() + " must require at least 1 approval");
			}
			int memberCount = dto.getMemberIds() == null ? 0 : dto.getMemberIds().size();
			if (dto.getRequiredApprovals() > memberCount) {
				throw new ValidationException(String.format(
						"Tier %d requires %d approvals but only has %d member(s) selected",
						dto.getTierLevel(), dto.getRequiredApprovals(), memberCount));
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
								"Tier " + dto.getTierLevel() + " missing limit for " + c));
				if (max.signum() <= 0) {
					throw new ValidationException("Limit amounts must be greater than zero");
				}
				if (previous != null && max.compareTo(previous) <= 0) {
					throw new ValidationException(String.format(
							"Tier %d limit for %s must be greater than the previous tier",
							dto.getTierLevel(), c));
				}
				previous = max;
			}
		}
	}

	// ---------------- helpers ----------------

	private Set<User> resolveMembers(String participantId, List<String> memberIds) {
		if (memberIds == null) return new HashSet<>();
		Set<User> users = new HashSet<>();
		for (String userId : memberIds) {
			userService.getClientUser(participantId, userId).ifPresent(users::add);
		}
		return users;
	}

	private void rebuildLimits(ApprovalTier tier, List<ApprovalTierLimitDto> dtos) {

		if (tier.getLimits() == null) {
			tier.setLimits(new ArrayList<>());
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
