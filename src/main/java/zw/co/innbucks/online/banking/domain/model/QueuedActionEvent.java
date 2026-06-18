package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.online.banking.domain.enums.ApprovalState;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;

@Getter
@Setter
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "queued_action_events",
		indexes = {
				// Events are always loaded by their parent action (the @OneToMany FK) — on every
				// approval and detail load. Unindexed it is a sequential scan on a table that grows
				// with every approval event. Name MUST match docs/db/approval-indexes.sql so a
				// prior concurrent build is recognised and ddl-auto doesn't re-create it.
				@Index(name = "queued_action_event_action_id_index", columnList = "actionId"),
		})
@Where(clause = "deleted is null")
public class QueuedActionEvent extends AbstractEntity {

	private String         createdBy;
	@Enumerated(EnumType.STRING)
	private ApprovalStatus status;
	private String         reference;
	@Enumerated(EnumType.STRING)
	private ApprovalState  state;
	private String         token;
	private String         message;
	private String         responseDescription;

	// Tier this event was for. Null for non-TIERED actions.
	private Integer        tierLevel;

	// PCI DSS 10.2 / ISO 27001 A.12.4 audit capture. Stamped on every approval event
	// across all auth types (SIMPLE/BASIC/EXTENDED/TIERED) at the point the event is recorded.
	@Column(length = 64)
	private String         ipAddress;
	@Column(length = 512)
	private String         userAgent;

}
