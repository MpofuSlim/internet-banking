package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.online.banking.domain.enums.AnchorStatus;

@Data
@Entity
@SuperBuilder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "anchors",
		indexes = {
				@Index(name = "anchors_status_index", columnList = "status"),
				@Index(name = "anchors_created_index", columnList = "created"),
				@Index(name = "anchors_deleted_index", columnList = "deleted"),
				@Index(name = "anchors_name_index", columnList = "name"),
				@Index(name = "anchors_participant_id_index", columnList = "participantId")
		},
		uniqueConstraints = {
				@UniqueConstraint(name = "uk_anchors_participant_id", columnNames = "participantId")
		})
@Where(clause = "deleted is null")
public class Anchor extends AbstractEntity {

	@Column(nullable = false)
	private String participantId;

	@Column(nullable = false)
	private String name;

	private String registrationNumber;
	private String address;
	private String contactEmail;
	private String contactPhone;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private AnchorStatus status;

	private String createdByName;

	@Column(columnDefinition = "TEXT")
	private String notes;
}
