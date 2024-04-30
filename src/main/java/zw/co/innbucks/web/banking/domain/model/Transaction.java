package zw.co.innbucks.web.banking.domain.model;

import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.web.banking.domain.enums.ExtendedType;
import zw.co.innbucks.web.banking.domain.enums.TranStatus;
import zw.co.innbucks.web.banking.domain.enums.TranType;

import java.math.BigDecimal;

@Data
@Entity
@SuperBuilder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "transactions",
		indexes = {
				@Index(name = "transaction_amount_index", columnList = "amount"),
				@Index(name = "transaction_status_index", columnList = "status"),
				@Index(name = "transaction_tran_type_index", columnList = "type"),
				@Index(name = "transaction_extended_type_index", columnList = "extendedType"),
				@Index(name = "transaction_deleted_index", columnList = "deleted"),
				@Index(name = "transaction_created_index", columnList = "created"),
				@Index(name = "transaction_destination_account_index", columnList = "destinationAccount"),
				@Index(name = "transaction_source_account_id_index", columnList = "sourceAccountId")
		})
@Where(clause = "deleted is null")
public class Transaction extends AbstractEntity {

	private BigDecimal   amount;
	private TranStatus   status;
	private Currency     currency;
	private String       reference;
	private String       narration;
	private String       clientId;
	private String       initiatedBy;
	private String       sourceAccountId;
	private String       destinationAccount;
	private TranType     type;
	private ExtendedType extendedType;
}
