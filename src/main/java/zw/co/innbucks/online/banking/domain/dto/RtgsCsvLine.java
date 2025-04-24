package zw.co.innbucks.online.banking.domain.dto;

import lombok.Data;

import java.math.BigDecimal;

@Data
public class RtgsCsvLine {

	private String     beneficiaryBank;
	private String     beneficiaryAccount;
	private String     narration;
	private BigDecimal amount;
	private boolean    imttWaived;
	private String     imttWaiverReason;
}
