package zw.co.innbucks.online.banking.domain.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class CreateSystemSettingRequest {

	@NotBlank(message = "Setting key is required")
	private String key;

	private String value;

	private String description;

	private boolean jsonValue = false;
}
