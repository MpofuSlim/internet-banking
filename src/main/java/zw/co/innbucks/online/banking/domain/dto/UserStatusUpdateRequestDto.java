package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.Data;
import zw.co.innbucks.online.banking.domain.enums.UserStatus;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class UserStatusUpdateRequestDto {

	private String     userId;
	@Enumerated(EnumType.STRING)
	private UserStatus status;

}
