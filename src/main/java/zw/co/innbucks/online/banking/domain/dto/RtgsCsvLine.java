package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Data;
import org.apache.commons.lang3.StringUtils;

import java.math.BigDecimal;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonPropertyOrder({"beneficiaryBank", "beneficiaryAccount", "beneficiaryName", "narration", "amount"})
public class RtgsCsvLine {

	private String     sourceAccount;
	private String     beneficiaryBank;
	private String     beneficiaryAccount;
	private String     beneficiaryName;
	private String     narration;
	private BigDecimal amount;


	public boolean isValidRequest() {

		return StringUtils.isNotBlank(beneficiaryBank) && StringUtils.isNotBlank(beneficiaryAccount)
				&& StringUtils.isNotBlank(beneficiaryName) && StringUtils.isNotBlank(narration)
				&& amount != null;
	}
}
