package zw.co.innbucks.web.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import zw.co.innbucks.core.dto.BaseDto;
import zw.co.innbucks.core.dto.enums.Currency;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class ClientAccountDto extends BaseDto {

	private String   name;
	private String   mask;
	private Currency currency;
	private String   accountNumber;
	private boolean  defaultAccount;
	private String   accountType;
	private String   branchId;
	private String   branchName;
	private String   clientId;
}
