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
import zw.co.innbucks.online.banking.domain.enums.TranStatus;

import java.math.BigDecimal;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class ServiceRequestBatchDto extends BaseDto {

	private String       clientId;
	@Enumerated(EnumType.STRING)
	private TranStatus   status;
	@Enumerated(EnumType.STRING)
	private Currency     currency;
	private String       reference;
	private String       sourceAccount;
	private String       sourceAccountName;
	private String       feeAccount;
	private String       initiatedBy;
	private String       initiatorName;
	private List<String> approvedBy;
	private List<String> rejectedBy;
	private List<String> notificationEmails;
	private String       rejectedReason;
	private String       responseDescription;
	private String       fileName;
	// Summary fields the view controller fills from the child instructions (not stored on the entity).
	// Headline = the full uploaded figures; the split shows the terminal outcomes — Submitted (approved)
	// vs Rejected. No "pending" bucket: instructions are only pending before approval (when the whole
	// batch is pending anyway), so it adds nothing to the summary.
	private BigDecimal   totalAmount;
	private long         instructionCount;
	private BigDecimal   submittedAmount;
	private long         submittedCount;
	private BigDecimal   rejectedAmount;
	private long         rejectedCount;

}
