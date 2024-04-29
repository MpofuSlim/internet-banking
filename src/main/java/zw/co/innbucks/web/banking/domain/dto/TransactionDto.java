package zw.co.innbucks.web.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import zw.co.innbucks.core.dto.BaseDto;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.web.banking.domain.enums.ExtendedType;
import zw.co.innbucks.web.banking.domain.enums.TranStatus;
import zw.co.innbucks.web.banking.domain.enums.TranType;

import java.math.BigDecimal;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class TransactionDto extends BaseDto {

	private TranType     type;
	private BigDecimal   amount;
	private TranStatus   status;
	private String       clientId;
	private Currency     currency;
	private String       reference;
	private String       narration;
	private String       initiatedBy;
	private ExtendedType extendedType;
	private String       sourceAccountId;
	private String       destinationAccount;

}
