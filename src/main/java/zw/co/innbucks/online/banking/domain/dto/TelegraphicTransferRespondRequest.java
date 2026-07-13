package zw.co.innbucks.online.banking.domain.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.List;

/** Client's in-app response to a telegraphic-transfer information request. */
@Data
public class TelegraphicTransferRespondRequest {

	@NotBlank(message = "A message is required")
	private String message;

	/** Upload-first attachment session ids carrying the client's response documents (optional). */
	private List<String> attachmentSessionIds;
}
