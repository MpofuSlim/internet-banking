package zw.co.innbucks.web.banking.service;

import zw.co.innbucks.core.dto.AccountDetailsDto;
import zw.co.innbucks.core.dto.profile.BalanceInquiryResponse;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.web.banking.domain.model.ClientAccount;
import zw.co.innbucks.web.banking.domain.model.Transaction;

public interface TransactionService extends JpaCrudService<Transaction> {



	AccountDetailsDto getAccountDetails(String accountNumber);

	BalanceInquiryResponse getAccountBalance(ClientAccount clientAccount);

}
