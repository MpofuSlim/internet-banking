package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Data;
import org.apache.commons.lang3.StringUtils;

import java.math.BigDecimal;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonPropertyOrder({"beneficiaryAccount", "narration", "amount"})
public class TransferCsvLive {

	private String     sourceAccount;
	private String     beneficiaryAccount;
	private String     narration;
	private BigDecimal amount;


	public boolean isValidRequest() {

		return StringUtils.isNotBlank(beneficiaryAccount) && StringUtils.isNotBlank(narration) && amount != null;
	}

}
