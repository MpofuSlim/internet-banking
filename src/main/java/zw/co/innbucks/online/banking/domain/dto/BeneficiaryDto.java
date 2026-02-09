package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import zw.co.innbucks.core.dto.BaseDto;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.domain.enums.BeneficiaryStatus;
import zw.co.innbucks.online.banking.domain.enums.BeneficiaryType;

import java.time.LocalDateTime;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class BeneficiaryDto extends BaseDto {

	@NotBlank(message = "Beneficiary name is required")
	@Size(max = 100, message = "Beneficiary name must not exceed 100 characters")
	private String              name;

	@NotNull(message = "Beneficiary type is required")
	@Enumerated(EnumType.STRING)
	private BeneficiaryType     type;

	@NotBlank(message = "Account number is required")
	@Size(max = 50, message = "Account number must not exceed 50 characters")
	private String              accountNumber;

	@Size(max = 255, message = "Account name must not exceed 255 characters")
	private String              accountName;

	@Enumerated(EnumType.STRING)
	private Currency            currency;

	// RTGS-specific (validated conditionally in service)
	private String              bankId;
	private String              bankName;
	private String              swiftCode;

	// Read-only fields (populated by service/mapper)
	@Enumerated(EnumType.STRING)
	private BeneficiaryStatus   status;
	private String              clientId;
	private String              initiatedBy;
	private String              initiatorName;
	private List<String>        approvedBy;
	private List<String>        rejectedBy;
	private String              rejectedReason;
	private String              responseCode;
	private String              responseDescription;
	private LocalDateTime       lastUsed;
	private Integer             usageCount;
}
