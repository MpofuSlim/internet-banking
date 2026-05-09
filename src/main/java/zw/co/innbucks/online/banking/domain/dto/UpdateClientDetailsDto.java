package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.Data;
import zw.co.innbucks.online.banking.domain.enums.AuthType;

import java.math.BigDecimal;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class UpdateClientDetailsDto {

	@NotBlank(message = "Name is required")
	@Size(max = 255, message = "Name must not exceed 255 characters")
	private String name;

	@NotBlank(message = "Email is required")
	@Email(message = "Invalid email format")
	private String email;

	@NotNull(message = "Auth type is required")
	@Enumerated(EnumType.STRING)
	private AuthType authType;

	@NotNull(message = "Two factor auth enabled is required")
	private Boolean twoFactorAuthEnabled;

	@NotNull(message = "RTGS STP enabled is required")
	private Boolean rtgsStpEnabled;

	private Boolean invoiceDiscountingEnabled;

	@PositiveOrZero(message = "Discounting facility limit cannot be negative")
	private BigDecimal discountingFacilityLimit;

}
