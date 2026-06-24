package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.dto.ApprovalTierDto;
import zw.co.innbucks.online.banking.domain.dto.TierContextDto;
import zw.co.innbucks.online.banking.domain.model.ApprovalTier;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;

import java.math.BigDecimal;
import java.util.List;

/**
 * Authority-threshold approval levels (the AuthType.TIERED model, aligned with the
 * delegation-of-authority matrices used by corporates and NGOs):
 *  - a "tier" is an AUTHORITY LEVEL; each user belongs to exactly ONE level;
 *  - an action's amount sets its REQUIRED level (the lowest level whose limit covers it)
 *    plus that level's quorum (requiredApprovals);
 *  - anyone AT OR ABOVE the required level can provide one of the quorum's approvals —
 *    a senior approver's signature covers any lower level's requirement;
 *  - one approval per user per action, and the initiator can never approve.
 */
public interface ApprovalTierService extends JpaCrudService<ApprovalTier> {

	List<ApprovalTier> getTiers(String participantId);

	// Replace-all save: levels absent from the incoming list are soft-deleted; existing
	// (by id) are updated; new (no id) are created. Audit log row written on every call.
	List<ApprovalTier> saveTiers(String participantId, List<ApprovalTierDto> tiers);

	// Returns the lowest authority level whose limit for the given currency covers the amount.
	// Throws if no level defines that currency, the amount exceeds the top level's ceiling, or
	// the participant has no levels at all. Declared checked so the initiation flow MUST handle
	// it — jakarta @Transactional commits on checked exceptions, and an unhandled escape used
	// to leave the caller's already-saved resource as an unapprovable orphan with no action.
	int determineRequiredTier(String participantId, BigDecimal amount, Currency currency)
			throws ValidationException;

	// Same as above but against an already-loaded tier list — lets the initiation flow load the
	// tiers ONCE and reuse them for both routing and the quorum snapshot (avoids a second getTiers).
	int determineRequiredTier(List<ApprovalTier> tiers, BigDecimal amount, Currency currency)
			throws ValidationException;

	// Live eligibility check — must be called at BOTH initiateActionApproval() (token issue)
	// AND authorizeAction() (submit); membership can change between the two. True when the
	// user's authority level is AT OR ABOVE the required level.
	boolean isEligibleApprover(String participantId, String userId, int requiredLevel);

	// The user's authority level — one level per user (enforced by validateTiers). Null when
	// the user holds no level. Defensive max() if pre-rule data still has multi-level users.
	Integer authorityLevelOf(String participantId, String userId);

	// Fails CLOSED (IllegalStateException) when the level is not configured — used as the live
	// fallback in quorum decisions, where a default of 0 would auto-satisfy "approved >= needed"
	// and complete an approval with zero votes.
	int getRequiredApprovals(String participantId, int tierLevel);

	// Point-in-time quorum snapshot: level -> requiredApprovals for levels 1..requiredLevel.
	// Captured onto the QueuedAction at initiation so in-flight completion never re-reads live
	// config (which back office may edit afterwards).
	java.util.Map<Integer, Integer> captureQuorumSnapshot(String participantId, int requiredTier);

	// Overload against an already-loaded tier list (see determineRequiredTier overload).
	java.util.Map<Integer, Integer> captureQuorumSnapshot(List<ApprovalTier> tiers, int requiredTier);

	// Full pre-save validation: sequential levels, one level per user, quorum satisfiable by
	// the users at-or-above each level, strictly increasing limits per currency. Throws
	// ValidationException with the first failure encountered.
	void validateTiers(String participantId, List<ApprovalTierDto> tiers);

	// Approval-progress context for a TIERED queued action: required level, quorum, qualifying
	// approvers and who has acted. Returns null if the action isn't TIERED. Used by the client
	// transaction-detail page.
	TierContextDto getTierContext(QueuedAction queuedAction, String currentUserId);

}
