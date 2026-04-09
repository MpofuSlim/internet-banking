package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import zw.co.innbucks.core.dto.BaseDto;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.domain.enums.AccountStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class ClientAccountDto extends BaseDto {

	private String        name;
	private String        mask;
	private String        branchId;
	private Currency      currency;
	private String        clientId;
	private String        productId;
	private String        branchName;
	private String        accountType;
	private String        productName;
	private String        mobileNumber;
	private LocalDateTime lastDebitDate;
	private String        accountNumber;
	private AccountStatus accountStatus;
	private BigDecimal    minimumBalance;
	private boolean       defaultAccount;
	private boolean       readOnlyAccount;
	private LocalDateTime lastCreditDate;
	private BigDecimal    lastDebitAmount;
	private BigDecimal    lastCreditAmount;
	private LocalDate     accountOpenedDate;
	private String        responseCode;
	private String        responseDescription;
	private boolean       zimraTaxAccount;
}
