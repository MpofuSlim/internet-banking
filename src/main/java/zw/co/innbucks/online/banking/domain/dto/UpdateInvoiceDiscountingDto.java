package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Future;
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

	// Facility expiry registered on the BankersRealm limit (p_AddRDLimitClients @ExpiryDate). Optional —
	// when blank the bank-side defaults to a far-future expiry (serviceConfig.invoiceDiscountingDefaultExpiryYears).
	@Future(message = "Supplier limit expiry must be a future date")
	private LocalDate discountingSupplierLimitExpiry;

	private Boolean invoiceDiscountingDebtorEnabled;

	@PositiveOrZero(message = "Debtor limit cannot be negative")
	private BigDecimal discountingDebtorLimit;

	@Size(max = 50, message = "Bank client ID must not exceed 50 characters")
	private String bankClientId;
}
