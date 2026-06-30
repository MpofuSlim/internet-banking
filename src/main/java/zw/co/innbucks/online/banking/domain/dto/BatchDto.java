package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import zw.co.innbucks.core.dto.BaseDto;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.domain.enums.BatchEntryValidationMode;
import zw.co.innbucks.online.banking.domain.enums.BatchType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;

import java.math.BigDecimal;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class BatchDto extends BaseDto {

	@Enumerated(EnumType.STRING)
	private BatchType    type;
	@Enumerated(EnumType.STRING)
	private TranStatus   status;
	@Enumerated(EnumType.STRING)
	private Currency     currency;
	@Enumerated(EnumType.STRING)
	private BatchEntryValidationMode entryValidationMode;
	private String       reference;
	private String       initiatedBy;
	private String       sourceAccount;
	private String       sourceAccountBranch;
	private String       initiatorName;
	private BigDecimal   totalAmount;
	private BigDecimal   successfulAmount;
	private BigDecimal   failedAmount;
	private BigDecimal   pendingAmount;
	private long         totalEntries      = 0L;
	private long         successfulEntries = 0L;
	private long         failedEntries     = 0L;
	private long         pendingEntries    = 0L;
	private List<String> approvedBy;
	private List<String> rejectedBy;
	private String       rejectedReason;
	private boolean      multiSourceAccount;
	private boolean      imttWaived;
	private String       imttWaiverReason;
	private String       debitReference;
	private String       responseDescription;

}
