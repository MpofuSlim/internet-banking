package zw.co.innbucks.online.banking.domain.dto;

import lombok.Data;

@Data
public class UpdateSystemSettingRequest {

	private String value;
	private boolean enabled = true;
}
