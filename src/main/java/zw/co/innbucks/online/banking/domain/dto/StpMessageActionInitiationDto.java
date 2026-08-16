package zw.co.innbucks.online.banking.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * A maker raising an STP message action. Resubmit needs only the reason; repair will add its
 * proposed-changes map here later.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StpMessageActionInitiationDto {

	@NotBlank(message = "A reason is required")
	@Size(max = 500, message = "The reason must be 500 characters or fewer")
	private String reason;

}
