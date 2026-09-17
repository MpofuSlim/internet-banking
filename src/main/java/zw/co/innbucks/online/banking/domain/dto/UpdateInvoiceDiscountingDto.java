package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class UpdateInvoiceDiscountingDto {

	private Boolean invoiceDiscountingSupplierEnabled;

	@PositiveOrZero(message = "Supplier limit cannot be negative")
	private BigDecimal discountingSupplierLimit;

	// Facility expiry registered on the BankersRealm limit (p_AddRDLimitClients @ExpiryDate). Required
	// whenever the corporate is enabled as a supplier (enforced in the service, where supplier state is
	// known) — it caps the invoice due dates the supplier may discount against.
	@Future(message = "Supplier limit expiry must be a future date")
	private LocalDate discountingSupplierLimitExpiry;

	// Both required whenever the corporate is enabled as a supplier (enforced in the service, where the
	// resulting supplier state is known). Zero is legitimate — a fee-free or interest-free facility is a
	// commercial decision, not a mistake — so the floor is PositiveOrZero, not Positive.
	@PositiveOrZero(message = "Discount rate cannot be negative")
	private BigDecimal discountingDiscountRate;

	@PositiveOrZero(message = "Fee rate cannot be negative")
	private BigDecimal discountingFeeRate;

	private Boolean invoiceDiscountingDebtorEnabled;

	@PositiveOrZero(message = "Debtor limit cannot be negative")
	private BigDecimal discountingDebtorLimit;

	@Size(max = 50, message = "Bank client ID must not exceed 50 characters")
	private String bankClientId;

	// The supplier's OD (facility) account at the bank. Required whenever the corporate is enabled as a
	// supplier (enforced in the service, where the resulting supplier state is known) — without it the
	// disbursement chain has no account to raise the application on.
	@Size(max = 30, message = "Facility account must not exceed 30 characters")
	@Pattern(regexp = "^\\d*$", message = "Facility account must be digits only")
	private String bankFacilityAccount;
}
