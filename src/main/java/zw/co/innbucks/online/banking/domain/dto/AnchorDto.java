package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import zw.co.innbucks.core.dto.BaseDto;
import zw.co.innbucks.online.banking.domain.enums.AnchorStatus;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class AnchorDto extends BaseDto {

	@NotBlank(message = "Corporate client is required")
	private String       participantId;

	private String       name;
	private String       registrationNumber;
	private String       address;
	private String       contactEmail;
	private String       contactPhone;

	private AnchorStatus status;

	private String       createdByName;
	private String       notes;
}
