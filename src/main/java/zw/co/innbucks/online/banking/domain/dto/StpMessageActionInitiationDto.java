package zw.co.innbucks.online.banking.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.Map;

/**
 * A maker raising an STP message action. Resubmit and reprocess need only the reason; repair
 * also carries the proposed field changes (validated against the repair whitelist in the
 * service, and again by trustlink as the authority).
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

	/** Proposed field changes, keyed by trustlink field name — REPAIR only; ignored elsewhere. */
	private Map<String, String> changes;

}
