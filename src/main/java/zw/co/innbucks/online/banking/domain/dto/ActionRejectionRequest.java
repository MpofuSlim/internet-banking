package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class ActionRejectionRequest {

	@NotBlank(message = "Request ID is required")
	private String requestId;
	private String requestEntryId;
	@Size(max = 300, message = "Rejection reason must not exceed 300 characters")
	private String message;

}
