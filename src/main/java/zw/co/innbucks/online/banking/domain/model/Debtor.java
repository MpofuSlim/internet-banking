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
import zw.co.innbucks.online.banking.domain.enums.DebtorStatus;

@Data
@Entity
@SuperBuilder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "debtors",
		indexes = {
				@Index(name = "debtors_status_index", columnList = "status"),
				@Index(name = "debtors_created_index", columnList = "created"),
				@Index(name = "debtors_deleted_index", columnList = "deleted"),
				@Index(name = "debtors_name_index", columnList = "name"),
				@Index(name = "debtors_participant_id_index", columnList = "participantId")
		},
		uniqueConstraints = {
				@UniqueConstraint(name = "uk_debtors_participant_id", columnNames = "participantId")
		})
@Where(clause = "deleted is null")
public class Debtor extends AbstractEntity {

	@Column(nullable = false)
	private String participantId;

	@Column(nullable = false)
	private String name;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private DebtorStatus status;

	private String createdByName;

	@Column(columnDefinition = "TEXT")
	private String notes;
}
