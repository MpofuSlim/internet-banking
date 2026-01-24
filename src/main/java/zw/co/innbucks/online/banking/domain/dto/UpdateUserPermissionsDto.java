package zw.co.innbucks.online.banking.domain.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

@Data
public class UpdateUserPermissionsDto {

	@NotNull(message = "Permissions list is required")
	private List<String> permissions;

}
