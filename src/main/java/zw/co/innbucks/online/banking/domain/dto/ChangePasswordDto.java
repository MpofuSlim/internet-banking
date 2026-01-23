package zw.co.innbucks.online.banking.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class ChangePasswordDto {

	@NotBlank(message = "Current password is required")
	private String currentPassword;

	@NotBlank(message = "New password is required")
	@Size(min = 8, max = 30, message = "Password must be between 8 and 30 characters")
	private String newPassword;

	@NotBlank(message = "Password confirmation is required")
	private String confirmPassword;
}
