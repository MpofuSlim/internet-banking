package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.PositiveOrZero;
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
}
