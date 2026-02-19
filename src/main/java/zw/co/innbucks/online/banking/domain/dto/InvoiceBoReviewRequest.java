package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class InvoiceBoReviewRequest {

	@NotNull(message = "Approved amount is required")
	@Positive(message = "Approved amount must be greater than zero")
	private BigDecimal approvedAmount;

	@Size(max = 500, message = "Adjustment reason must not exceed 500 characters")
	private String adjustmentReason;

	private boolean anchorVerified;
}
