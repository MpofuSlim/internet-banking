package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import zw.co.innbucks.core.dto.BaseDto;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.enums.AuthType;

import java.math.BigDecimal;
import java.time.LocalDate;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class ParticipantDto extends BaseDto {

	private String          name;
	private String          email;
	private long            numberOfUsers;
	private long            numberOfAccounts;
	@JsonProperty(value = "type")
	@Enumerated(EnumType.STRING)
	private ParticipantType participantType;
	private boolean         isActive;
	@Enumerated(EnumType.STRING)
	private AuthType        authType;
	private boolean         twoFactorAuthEnabled;
	private boolean         rtgsStpEnabled;
	private boolean         invoiceDiscountingSupplierEnabled;
	private boolean         invoiceDiscountingDebtorEnabled;
	private BigDecimal      discountingSupplierLimit;
	private LocalDate       discountingSupplierLimitExpiry;
	private BigDecimal      discountingDebtorLimit;
	private BigDecimal      discountingDiscountRate;
	private BigDecimal      discountingFeeRate;
	private String          bankClientId;
	private String          bankFacilityAccount;
	private String          bankLimitId;
	private String          bankLimitRefNo;
	private BigDecimal      outstandingAmount;
	private String          tin;
	private String          taxpayerName;
}
