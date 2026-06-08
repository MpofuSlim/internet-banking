package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.dto.ApprovalTierDto;
import zw.co.innbucks.online.banking.domain.dto.TierContextDto;
import zw.co.innbucks.online.banking.domain.model.ApprovalTier;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;

import java.math.BigDecimal;
import java.util.List;

public interface ApprovalTierService extends JpaCrudService<ApprovalTier> {

	List<ApprovalTier> getTiers(String participantId);

	// Replace-all save: tiers absent from the incoming list are soft-deleted; existing
	// (by id) are updated; new (no id) are created. Audit log row written on every call.
	List<ApprovalTier> saveTiers(String participantId, List<ApprovalTierDto> tiers);

	// Returns the lowest tierLevel whose limit for the given currency covers the amount.
	// Throws if no tier defines that currency or if the participant has no tiers at all.
	int determineRequiredTier(String participantId, BigDecimal amount, Currency currency);

	// Live membership check — must be called at BOTH initiateActionApproval() (token issue)
	// AND authorizeAction() (submit). Membership can change between the two and a stale
	// token alone does not justify approval.
	boolean isEligibleApprover(String participantId, String userId, int tierLevel);

	// Parallel-mode eligibility — true if the user is in ANY tier's member list.
	boolean isEligibleApproverForAnyTier(String participantId, String userId);

	// Parallel-mode tier resolution — returns the LOWEST tier the user is in. Maps approvals
	// from multi-tier users (e.g. Directors in both Tier 2 and Tier 3) to the most
	// constrained slot. Returns null if the user is in no tier.
	Integer resolveTierForApprover(String participantId, String userId);

	// Parallel-mode completion check — true when every tier in [1..requiredTier] has at least
	// its requiredApprovals count of APPROVED events.
	boolean isParallelComplete(QueuedAction queuedAction);

	int getRequiredApprovals(String participantId, int tierLevel);

	// Point-in-time quorum snapshot for tiers 1..requiredTier: tierLevel -> requiredApprovals.
	// Captured onto the QueuedAction at initiation so in-flight progression never re-reads live
	// tier config (which back office may edit afterwards).
	java.util.Map<Integer, Integer> captureQuorumSnapshot(String participantId, int requiredTier);

	// Count APPROVED events at the action's currentTier. Used to decide whether the current
	// tier is complete and the action should advance / be finalised.
	long countApprovedAtCurrentTier(QueuedAction queuedAction);

	// Full pre-save validation. Throws ValidationException with the first failure encountered.
	// Exposed on the interface (rather than a private impl helper) so the back-office
	// save-preview flow can call it without committing.
	void validateTiers(String participantId, List<ApprovalTierDto> tiers);

	// Live tier context for a TIERED queued action. Returns null if the action isn't TIERED.
	// Used by the client transaction-detail page to render the tier progress stepper.
	TierContextDto getTierContext(QueuedAction queuedAction, String currentUserId);

	// Email addresses of the users at the given tier. Empty if the tier is not configured
	// or has no members. Used by the tier-advance notification trigger.
	List<String> getTierApproverEmails(String participantId, int tierLevel);

}
