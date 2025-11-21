package zw.co.innbucks.online.banking.domain.dto;

import java.time.LocalDateTime;

public interface OnlineBankingActivity {

	String getAccountNumber();

	String getName();

	String getEmail();

	String getMobileNumber();

	LocalDateTime getRegisteredOn();

	String getLastLoginOn();

	String getLastTransactionOn();
}
