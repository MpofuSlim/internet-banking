package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * A checker refusing a captured client change.
 *
 * <p>Its own type rather than the shared rejection request because the reason here is MANDATORY, and
 * the shared one deliberately permits a blank message — every other reject flow in the app relies on
 * that, so tightening it there would break them. A rejection the maker cannot act on is a request
 * they will simply capture again unchanged, so the requirement is enforced on the server and not
 * only in the browser.
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class ChangeRequestRejectionDto {

	@NotBlank(message = "Request ID is required")
	private String requestId;

	@NotBlank(message = "A reason is required to reject this request")
	@Size(max = 300, message = "The reason must not exceed 300 characters")
	private String message;
}
