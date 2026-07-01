package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Data;
import org.apache.commons.lang3.StringUtils;

import java.math.BigDecimal;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonPropertyOrder({"amount", "narration", "details"})
public class CashInstructionCsvLine {

	private BigDecimal amount;
	private String     narration;
	private String     details;


	public boolean isValidRequest() {

		return amount != null && StringUtils.isNotBlank(narration);
	}

}
