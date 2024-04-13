package zw.co.innbucks.web.banking.service;

import zw.co.innbucks.core.dto.AccountDetailsDto;
import zw.co.innbucks.core.dto.profile.BalanceInquiryResponse;
import zw.co.innbucks.web.banking.domain.model.ClientAccount;

public interface TransactionService {

	AccountDetailsDto getAccountDetails(String accountNumber);

	BalanceInquiryResponse getAccountBalance(ClientAccount clientAccount);

}
