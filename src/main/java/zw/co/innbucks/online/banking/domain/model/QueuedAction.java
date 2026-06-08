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
import zw.co.innbucks.online.banking.domain.enums.AuthType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
		})
@Where(clause = "deleted is null")
public class QueuedAction extends AbstractEntity {

	@Enumerated(EnumType.STRING)
	private Action                  action;
	@Enumerated(EnumType.STRING)
	private ActionStatus            status;
	private String                  createdBy;
	private String                  clientId;
	private String                  resourceId;
	@Transient
	private boolean                 isResourceEntry;
	@Enumerated(EnumType.STRING)
	private AuthType                authType;
	@Column(nullable = false)
	private boolean twoFactorAuthEnabled = true;

	// Tiered approval — null for non-TIERED actions. currentTier advances as each tier completes
	// in sequential mode; in parallel mode it stays null and per-tier counts drive completion.
	// requiredTier captured at creation from the action's amount + the participant's tier config.
	private Integer                 currentTier;
	private Integer                 requiredTier;

	// True if the participant ran in parallel mode at creation. Snapshot — mid-flight changes to
	// the participant's parallelApproval flag don't affect actions already in progress.
	// @ColumnDefault carries the default through to the SQL ALTER so ddl-auto=update can add the
	// NOT NULL column to a table that already has rows.
	@Column(nullable = false)
	@ColumnDefault("false")
	private boolean                 parallelApproval = false;

	// Quorum snapshot captured at creation for TIERED actions: tierLevel -> requiredApprovals for
	// tiers 1..requiredTier. Progression reads quorum from HERE, not live tier config, so a
	// mid-flight back-office edit (or a tier deletion) cannot shrink/auto-complete or deadlock an
	// action already in progress — the same point-in-time-policy binding the authType snapshot uses.
	// LAZY: only read during TIERED approval progression (inside the approval transaction), so it
	// must not tax the far more common non-TIERED QueuedAction loads. New table, so no ddl-auto
	// CHECK/NOT-NULL migration trap.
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

	// Optimistic locking — guards against concurrent approvals at the same tier double-counting.
	// Benefits BASIC/EXTENDED too (same race exists today, just rarer in practice).
	@Version
	private Long                    version;

}
