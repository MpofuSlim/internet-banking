package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import zw.co.innbucks.core.dto.BaseDto;
import zw.co.innbucks.core.dto.enums.Currency;

import java.math.BigDecimal;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class ApprovalTierLimitDto extends BaseDto {

	@NotNull(message = "Currency is required")
	@Enumerated(EnumType.STRING)
	private Currency   currency;

	@NotNull(message = "Maximum amount is required")
	@DecimalMin(value = "0.01", message = "Maximum amount must be greater than zero")
	private BigDecimal maxAmount;
}
