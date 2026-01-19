package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.Data;
import zw.co.innbucks.online.banking.domain.enums.Status;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class StatusUpdateDto {

	private String id;
	@Enumerated(EnumType.STRING)
	private Status status;

}
