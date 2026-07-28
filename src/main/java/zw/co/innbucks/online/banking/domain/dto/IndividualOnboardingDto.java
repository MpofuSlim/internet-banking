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

	// Mirrors CredentialServiceImpl, which is what actually runs. These bounds used to be wider (4-50,
	// hyphens allowed), so a username this DTO accepted was rejected DEEPER IN, after the participant had
	// already been flushed — rolling the whole onboarding back with a message that contradicted the form.
	@NotBlank(message = "Username is required")
	@Size(min = 5, max = 25, message = "Username must be between 5 and 25 characters")
	@Pattern(regexp = "^[a-zA-Z0-9][a-zA-Z0-9_.]*[a-zA-Z0-9]$",
			message = "Username must start and end with a letter or number, and can only contain letters, "
					+ "numbers, underscores and dots")
	private String username;

	/**
	 * Whether the client confirms transactions with a one-time code. Maps to
	 * {@code Participant.twoFactorAuthEnabled}; with it off, the individual's SIMPLE
	 * self-approval completes without a code — the "no authorization" experience.
	 */
	@NotNull(message = "Transaction confirmation preference is required")
	private Boolean transactionConfirmationEnabled;

}
