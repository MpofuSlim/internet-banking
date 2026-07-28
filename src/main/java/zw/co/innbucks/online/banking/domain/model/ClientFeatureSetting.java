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
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;

/**
 * One cell of the client feature matrix: whether a feature is available to a client type, or — when
 * {@code participantId} is set — to one specific client as an exception to its type's rule.
 *
 * <p>A type rule has {@code participantId = null}. A client override carries the client's id and wins
 * over the type rule for that client alone. {@code participantType} is always populated (the client's
 * own type on an override row) so the matrix can be read back per type without a join.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "client_feature_settings",
		indexes = {
				@Index(name = "client_feature_settings_feature_index", columnList = "feature"),
				@Index(name = "client_feature_settings_participant_type_index", columnList = "participantType"),
				@Index(name = "client_feature_settings_participant_id_index", columnList = "participantId"),
				@Index(name = "client_feature_settings_deleted_index", columnList = "deleted")
		})
@Where(clause = "deleted is null")
public class ClientFeatureSetting extends AbstractEntity {

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private ClientFeature   feature;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private ParticipantType participantType;

	/** Null for a type rule; set for a single-client exception, which beats the type rule. */
	private String          participantId;

	@Builder.Default
	@Column(nullable = false)
	@ColumnDefault("false")
	private boolean         enabled = false;
}
