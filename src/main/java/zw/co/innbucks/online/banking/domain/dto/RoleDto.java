package zw.co.innbucks.online.banking.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import zw.co.innbucks.core.dto.BaseDto;

import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
public class RoleDto extends BaseDto {

	@NotBlank(message = "Role name is required")
	private String name;

	private String description;

	private boolean systemRole;

	/** SystemPermission enum names, validated against the back office catalog on write. */
	@NotEmpty(message = "A role must have at least one permission")
	private List<String> permissions;

	/** Read-only: how many users currently hold this role. */
	private long userCount;
}
