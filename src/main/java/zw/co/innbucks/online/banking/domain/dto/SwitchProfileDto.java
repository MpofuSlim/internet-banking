package zw.co.innbucks.online.banking.domain.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** The profile a user is switching their session to. Validated server-side against their active links. */
@Data
public class SwitchProfileDto {

	@NotBlank(message = "Profile is required")
	private String participantId;
}
