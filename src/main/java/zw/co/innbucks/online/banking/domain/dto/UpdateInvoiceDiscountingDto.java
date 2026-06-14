package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class UpdateInvoiceDiscountingDto {

	private Boolean invoiceDiscountingSupplierEnabled;

	@PositiveOrZero(message = "Supplier limit cannot be negative")
	private BigDecimal discountingSupplierLimit;

	private Boolean invoiceDiscountingDebtorEnabled;

	@PositiveOrZero(message = "Debtor limit cannot be negative")
	private BigDecimal discountingDebtorLimit;

	@Size(max = 50, message = "BR client ID must not exceed 50 characters")
	private String brClientId;
}
