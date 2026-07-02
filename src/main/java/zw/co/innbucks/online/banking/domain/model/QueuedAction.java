package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.CascadeType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import jakarta.persistence.Version;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.ApprovalState;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuthType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Getter
@Setter
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "queued_actions",
		indexes = {
				@Index(name = "queued_action_status_index", columnList = "status"),
				@Index(name = "queued_action_action_index", columnList = "action"),
				@Index(name = "queued_action_client_id_index", columnList = "clientId"),
				@Index(name = "queued_action_group_id_index", columnList = "groupId"),
				// getActionByResource(resourceId, clientId) runs on every approval + detail load
				// (resolve action, initiate approval, cancel). resource_id was unindexed — a
				// sequential scan that grows with every action. Composite matches the exact lookup.
				// Name MUST match docs/db/approval-indexes.sql (see note on the events index).
				@Index(name = "queued_action_resource_id_index", columnList = "resourceId, clientId"),
		})
@Where(clause = "deleted is null")
public class QueuedAction extends AbstractEntity {

	@Enumerated(EnumType.STRING)
	private Action                  action;
	@Enumerated(EnumType.STRING)
	private ActionStatus            status;
	private String                  createdBy;
	private String                  clientId;
	// Department (Group) of the back office initiator; stamped at action creation so approval
	// segregation can match the approver's department to the initiator's without re-loading them.
	private String                  groupId;
	private String                  resourceId;
	@Transient
	private boolean                 isResourceEntry;
	// Set by scheduled/system callers (e.g. standing-order per-execution emission) that run on a
	// job thread with no SecurityContext. Lets initiateAction skip the interactive initiator-permission
	// gate for these, which would otherwise always FORBID a due execution (no authenticated user).
	// Transient: a per-call hint, never persisted — request-thread callers leave it false.
	@Transient
	private boolean                 systemInitiated;
	@Enumerated(EnumType.STRING)
	private AuthType                authType;
	@Builder.Default
	@Column(nullable = false)
	@ColumnDefault("true")
	private boolean twoFactorAuthEnabled = true;

	// TIERED authority-threshold routing — null for non-TIERED actions. The required authority
	// LEVEL, captured at creation from the action's amount + the participant's level config.
	// Completion needs the level's quorum of distinct approvers AT OR ABOVE this level.
	private Integer                 requiredTier;

	// Quorum snapshot captured at creation for TIERED actions: level -> requiredApprovals.
	// Completion reads the required level's quorum from HERE, not live config, so a mid-flight
	// back-office edit (or a level deletion) cannot shrink/auto-complete or deadlock an action
	// already in progress — the same point-in-time-policy binding the authType snapshot uses.
	// LAZY: only read during TIERED approval (inside the approval transaction), so it must not
	// tax the far more common non-TIERED QueuedAction loads.
	@ElementCollection(fetch = FetchType.LAZY)
	@CollectionTable(name = "queued_action_tier_quorum",
			joinColumns = @JoinColumn(name = "queued_action_id"))
	@MapKeyColumn(name = "tier_level")
	@Column(name = "required_approvals")
	@Builder.Default
	private Map<Integer, Integer>   tierQuorumSnapshot = new HashMap<>();

	@JoinColumn(name = "actionId")
	@OneToMany(cascade = CascadeType.ALL, fetch = FetchType.LAZY)
	private List<QueuedActionEvent> actionEvents = new ArrayList<>();

	// Optimistic locking — guards against concurrent approvals double-counting toward the
	// quorum. Benefits BASIC/EXTENDED too (same race exists today, just rarer in practice).
	@Version
	private Long                    version;

	// THE single counting rule for the TIERED quorum: only APPROVED events that finished the
	// full approval gate sequence (state COMPLETED) count — a persisted-but-never-validated
	// event (state null/FAILED) never satisfies the quorum. Level eligibility and
	// one-vote-per-user are enforced BEFORE an event persists, so this count is the number of
	// distinct, qualified approvers. Lives on the entity (pure function of its own events) so
	// the engine, the tier context and tests all share one implementation.
	public long countCompletedApprovals() {
		if (actionEvents == null) {
			return 0;
		}
		return actionEvents.stream()
				.filter(e -> ApprovalStatus.APPROVED == e.getStatus())
				.filter(e -> ApprovalState.COMPLETED == e.getState())
				.count();
	}

	// A user's decision counts only once it COMPLETED the full approval gate. An event is
	// persisted (status APPROVED/REJECTED) BEFORE 2FA is verified, and a refused token throws a
	// checked exception that COMMITS under jakarta @Transactional — leaving a poison event
	// (state null) that never finished. Server-side counting, the engine's partial-approval check,
	// the tier UI context and the per-member status badge must all agree on this one rule, else an
	// approver the server re-enabled has the UI's approve button hidden (the 1.1.1 lockout, reopened
	// for TIERED). Single implementation here so the three call sites cannot drift.
	public Optional<QueuedActionEvent> findCompletedDecisionBy(String userId) {
		if (userId == null || actionEvents == null) {
			return Optional.empty();
		}
		return actionEvents.stream()
				.filter(e -> userId.equalsIgnoreCase(e.getCreatedBy()))
				.filter(e -> ApprovalState.COMPLETED == e.getState())
				.findFirst();
	}

	public boolean hasCompletedDecisionBy(String userId) {
		return findCompletedDecisionBy(userId).isPresent();
	}

}
