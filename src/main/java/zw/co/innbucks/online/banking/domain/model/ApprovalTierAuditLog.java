package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import zw.co.innbucks.core.jpa.AbstractEntity;

// Append-only log of approval-tier configuration changes. Auditors and compliance must see
// who changed what and when. Intentionally NO @Where(deleted is null) filter — soft-delete
// must not be able to hide history. The inherited 'deleted' column from AbstractEntity is
// left unused; do not call setDeleted() on this entity.
@Getter
@Setter
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "approval_tier_audit_logs",
		indexes = {
				@Index(name = "atal_participant_id_index", columnList = "participantId"),
				@Index(name = "atal_created_index", columnList = "created")
		})
public class ApprovalTierAuditLog extends AbstractEntity {

	@Column(nullable = false)
	private String participantId;

	@Column(nullable = false)
	private String actorUserId;

	@Column(columnDefinition = "TEXT")
	private String previousConfigJson;   // null on first save for this participant

	@Column(columnDefinition = "TEXT", nullable = false)
	private String newConfigJson;

	@Column(columnDefinition = "TEXT")
	private String diffSummary;          // human-readable, e.g. "raised Tier 2 USD max 50k -> 75k"

	@Column(length = 64)
	private String ipAddress;
	@Column(length = 512)
	private String userAgent;

}
