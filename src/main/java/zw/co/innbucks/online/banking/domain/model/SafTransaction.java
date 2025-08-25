package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.online.banking.domain.enums.SafType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;

import java.time.LocalDateTime;

@Getter
@Setter
@Entity
@SuperBuilder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "saf_transactions",
		indexes = {
				@Index(name = "saf_transaction_original_transaction_id_index", columnList = "originalTransactionId"),
				@Index(name = "saf_transaction_deleted_index", columnList = "deleted"),
				@Index(name = "saf_transaction_created_index", columnList = "created"),
				@Index(name = "saf_transaction_status_index", columnList = "status"),
				@Index(name = "saf_transaction_type_index", columnList = "type"),
				@Index(name = "saf_transaction_attempts_index", columnList = "attempts")
		},
		uniqueConstraints = {
				@UniqueConstraint(name = "saf_tran_unique_index",
						columnNames = {"deleted", "type", "originalTransactionId"})}
)
@Where(clause = "deleted is null")
public class SafTransaction extends AbstractEntity {

	@Enumerated(EnumType.STRING)
	private SafType       type;
	@Enumerated(EnumType.STRING)
	private TranStatus status;
	private int        attempts;
	private String        responseCode;
	private String        responseDescription;
	private String        upstreamReference;
	private LocalDateTime lastAttempt;
	@ManyToOne
	@JoinColumn(name = "originalTransactionId")
	private Transaction   transaction;

}
