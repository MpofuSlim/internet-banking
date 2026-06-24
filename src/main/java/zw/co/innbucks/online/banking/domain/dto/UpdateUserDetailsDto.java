package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class UpdateUserDetailsDto {

	@NotBlank(message = "First name is required")
	@Size(max = 100, message = "First name must not exceed 100 characters")
	private String firstName;

	@NotBlank(message = "Last name is required")
	@Size(max = 100, message = "Last name must not exceed 100 characters")
	private String lastName;

	@NotBlank(message = "Email is required")
	@Email(message = "Invalid email format")
	private String email;

	@NotBlank(message = "Mobile number is required")
	private String msisdn;

	// Optional on update — omit to leave the username unchanged (the admin user page never edits
	// it). When present (back office client user edit) it must still satisfy the format rules;
	// @Size/@Pattern skip a null value, so absence is allowed but a blank/invalid value is rejected.
	@Size(min = 5, max = 25, message = "Username must be between 5 and 25 characters")
	@Pattern(regexp = "^[a-zA-Z0-9][a-zA-Z0-9_.]*[a-zA-Z0-9]$",
			message = "Username must start and end with a letter or number, and can only contain letters, numbers, underscores and dots")
	private String username;

	// Department (Group) id — nullable; only back office users carry one. Blank clears it.
	private String groupId;

}
