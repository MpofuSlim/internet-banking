package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Data;

import java.math.BigDecimal;

@Data
@JsonPropertyOrder({"beneficiaryBank", "beneficiaryAccount", "beneficiaryName", "narration", "amount"})
public class RtgsCsvLine {

	private String     beneficiaryBank;
	private String     beneficiaryAccount;
	private String     beneficiaryName;
	private String     narration;
	private BigDecimal amount;
}
