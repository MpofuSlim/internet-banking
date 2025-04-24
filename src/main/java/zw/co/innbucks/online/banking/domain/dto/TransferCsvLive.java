package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Data;

import java.math.BigDecimal;

@Data
@JsonPropertyOrder({"beneficiaryAccount", "narration", "amount"})
public class TransferCsvLive {

	private String     beneficiaryAccount;
	private String     narration;
	private BigDecimal amount;

}
