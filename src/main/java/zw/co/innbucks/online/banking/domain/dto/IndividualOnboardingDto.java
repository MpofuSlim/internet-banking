package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * One-step onboarding of an individual (retail) client: the profile and its single
 * login user are captured together. Individuals never gain a second user, so there
 * is no separate add-user step and no permission picker — the permission set is fixed.
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class IndividualOnboardingDto {

	@NotBlank(message = "First name is required")
	@Size(max = 100, message = "First name must not exceed 100 characters")
	private String firstName;

	@NotBlank(message = "Surname is required")
	@Size(max = 100, message = "Surname must not exceed 100 characters")
	private String lastName;

	@NotBlank(message = "Email is required")
	@Email(message = "Invalid email format")
	private String email;

	@NotBlank(message = "Mobile number is required")
	@Pattern(regexp = "^[0-9]{9,15}$", message = "Mobile number must be 9 to 15 digits")
	private String msisdn;

	@NotBlank(message = "Username is required")
	@Size(min = 4, max = 50, message = "Username must be between 4 and 50 characters")
	@Pattern(regexp = "^[a-zA-Z0-9._-]+$",
			message = "Username may only contain letters, numbers, dots, underscores and hyphens")
	private String username;

	/**
	 * Whether the client confirms transactions with a one-time code. Maps to
	 * {@code Participant.twoFactorAuthEnabled}; with it off, the individual's SIMPLE
	 * self-approval completes without a code — the "no authorization" experience.
	 */
	@NotNull(message = "Transaction confirmation preference is required")
	private Boolean transactionConfirmationEnabled;

}
