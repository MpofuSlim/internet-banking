package zw.co.innbucks.online.banking.domain.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;
import zw.co.innbucks.core.dto.auth.AuthInterfaceResponseDto;
import zw.co.innbucks.online.banking.domain.enums.Action;

@Data
@NoArgsConstructor
@AllArgsConstructor
@ToString(callSuper = true)
@SuperBuilder(toBuilder = true)
@EqualsAndHashCode(callSuper = true)
public class ActionResponseDto extends AuthInterfaceResponseDto {

	private Action action;
	private String actionId;
	private String reference;
	private String resourceId;
	private String deliveryChannel;
	private boolean twoFactorAuthEnabled;
}
