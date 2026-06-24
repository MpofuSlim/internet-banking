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

import java.math.BigDecimal;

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
	@Builder.Default
	@Column(nullable = false)
	@ColumnDefault("true")
	private boolean twoFactorAuthEnabled = true;
	@Builder.Default
	@Column(nullable = false)
	@ColumnDefault("true")
	private boolean rtgsStpEnabled = true;

	private String  tin;
	private String  taxpayerName;

	@Column(nullable = false)
	private boolean invoiceDiscountingSupplierEnabled = false;

	@Column(nullable = false)
	private boolean invoiceDiscountingDebtorEnabled = false;

	private BigDecimal discountingSupplierLimit;

	private BigDecimal discountingDebtorLimit;
}
