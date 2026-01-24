package zw.co.innbucks.online.banking.domain.dto;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class UserRoleMatrix {

	private String  name;
	private String  description;
	private boolean assigned;
	private String  permissionSuffix;

}
