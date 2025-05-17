package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Builder;
import lombok.Data;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;

@Data
@Builder
@JsonIgnoreProperties(ignoreUnknown = true)
public class ActionApprovalRequest {

	@NotBlank(message = "Action Id is required")
	@Pattern(regexp = "[a-f0-9]{8}(?:-[a-f0-9]{4}){4}[a-f0-9]{8}", message = "Invalid action id")
	private String actionId;

	@NotBlank(message = "Token reference is required")
	@Pattern(regexp = "^[a-zA-Z0-9]{4,8}$", message = "Invalid reference")
	private String reference;

	@NotBlank(message = "Token is required")
	@Pattern(regexp = "^\\d{2,8}$", message = "Invalid token")
	private String token;

	private ApprovalStatus status;
	private String         message;
	private String         resourceId;
	private String         resourceEntryId;

}
