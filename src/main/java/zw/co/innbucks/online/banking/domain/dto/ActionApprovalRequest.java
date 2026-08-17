package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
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

	@Size(max = 8)
	@Pattern(regexp = "^\\d*$", message = "Invalid token")
	private String token;

	private ApprovalStatus status;
	private String         message;
	private String         resourceId;
	private String         resourceEntryId;

	// Optional — only enforced by flows whose approval carries terms acceptance
	// (invoice discounting recourse). Other action types ignore it.
	private Boolean        recourseTermsAccepted;

}
