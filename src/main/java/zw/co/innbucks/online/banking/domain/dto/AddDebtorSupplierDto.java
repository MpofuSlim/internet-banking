package zw.co.innbucks.online.banking.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.Data;

import java.math.BigDecimal;

/** Credit adds a supplier to an anchor's approved supplier list, with the rate the anchor suggested. */
@Data
public class AddDebtorSupplierDto {

	@NotBlank(message = "Supplier is required")
	private String supplierParticipantId;

	// Optional: an anchor may list a supplier without pricing them. Zero is legitimate (see the same
	// floor on UpdateInvoiceDiscountingDto) — a fee-free arrangement is a commercial decision.
	@PositiveOrZero(message = "Suggested discount rate cannot be negative")
	private BigDecimal suggestedDiscountRate;

	@PositiveOrZero(message = "Suggested fee rate cannot be negative")
	private BigDecimal suggestedFeeRate;
}
