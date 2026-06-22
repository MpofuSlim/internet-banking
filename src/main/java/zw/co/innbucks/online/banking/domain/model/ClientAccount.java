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
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.jpa.AbstractEntity;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "client_accounts",
		indexes = {
				@Index(name = "client_accounts_id_index", columnList = "id"),
				@Index(name = "client_accounts_deleted_index", columnList = "deleted"),
				@Index(name = "client_accounts_type_index", columnList = "accountType"),
				@Index(name = "client_accounts_currency_index", columnList = "currency"),
				@Index(name = "client_accounts_number_index", columnList = "accountNumber"),
				@Index(name = "client_accounts_read_only_index", columnList = "readOnlyAccount"),
				@Index(name = "client_accounts_mobile_number_index", columnList = "mobileNumber"),
				@Index(name = "client_accounts_branch_id_index", columnList = "branchId"),
				@Index(name = "client_accounts_participant_id_index", columnList = "participantId")
		})
@Where(clause = "deleted is null")
public class ClientAccount extends AbstractEntity {

	private String   name;
	private String   mask;
	@Enumerated(EnumType.STRING)
	private Currency currency;
	private String   accountNumber;
	private boolean  defaultAccount;
	private boolean  readOnlyAccount;
	private String   accountType;
	private String   mobileNumber;
	private String   branchId;
	private String   branchName;
	private String   participantId;
	@Builder.Default
	@Column(nullable = false)
	@ColumnDefault("false")
	private boolean  zimraTaxAccount = false;

}
