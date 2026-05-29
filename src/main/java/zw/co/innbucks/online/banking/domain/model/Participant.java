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
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "participants",
		indexes = {
				@Index(name = "participant_name_index", columnList = "name"),
				@Index(name = "participant_active_index", columnList = "active"),
				@Index(name = "participant_type_index", columnList = "participantType"),
				@Index(name = "participant_updated_index", columnList = "updated"),
				@Index(name = "participant_deleted_index", columnList = "deleted")
		})
@Where(clause = "deleted is null")
public class Participant extends AbstractEntity {

	private String          name;
	private String          email;
	@Enumerated(EnumType.STRING)
	private ParticipantType participantType;
	private boolean         active;
	@Enumerated(EnumType.STRING)
	private AuthType        authType;
	@Column(nullable = false)
	private boolean twoFactorAuthEnabled = true;
	@Column(nullable = false)
	private boolean rtgsStpEnabled = true;

	// Tiered approval mode. False (default) = sequential — Tier 1 must complete before Tier 2 begins.
	// True = parallel — every tier accepts approvals concurrently; completion is per-tier-quorum.
	// Only meaningful when authType == TIERED. @ColumnDefault carries the default through to the
	// SQL ALTER so ddl-auto=update can add the NOT NULL column to a table that already has rows.
	@Column(nullable = false)
	@ColumnDefault("false")
	private boolean parallelApproval = false;

	private String  tin;
	private String  taxpayerName;

}
