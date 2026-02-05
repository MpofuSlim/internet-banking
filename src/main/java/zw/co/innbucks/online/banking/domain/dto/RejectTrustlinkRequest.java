package zw.co.innbucks.online.banking.domain.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class RejectTrustlinkRequest {

	@NotBlank(message = "Rejection reason is required")
	private String reason;
}
