package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import zw.co.innbucks.core.dto.BaseDto;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class GroupDto extends BaseDto {

	@NotBlank(message = "Department name is required")
	private String  name;
	private String  participantId;
	private String  description;
	private boolean active;
	// Live count of users assigned to this department — shown per row on the departments table,
	// not persisted. Populated by the controller, mirroring RoleDto.userCount.
	private long    userCount;
}
