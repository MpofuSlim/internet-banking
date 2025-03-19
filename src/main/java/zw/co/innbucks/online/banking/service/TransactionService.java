package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.core.dto.AccountDetailsDto;
import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.core.dto.auth.ActionTokenRequestDto;
import zw.co.innbucks.core.dto.profile.BalanceInquiryResponse;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.QueuedActionResponseDto;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;
import zw.co.innbucks.online.banking.domain.model.Transaction;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface TransactionService extends JpaCrudService<Transaction> {

	QueuedActionResponseDto initiate(Transaction transaction);

	QueuedActionResponseDto initiateApproval(String transactionId);

	QueuedActionResponseDto resendToken(ActionTokenRequestDto request);

	AccountDetailsDto getAccountDetails(String accountNumber);

	Transaction processApproval(ActionApprovalRequest approvalRequest);

	Transaction cancelTransaction(String transactionId);

	BalanceInquiryResponse getAccountBalance(ClientAccount clientAccount);

	TransactionDto processRequest(TransactionDto transactionDto, Optional<Transaction> persistedTransOptional);

	List<Transaction> getClientTransactions(String clientId);

	List<Transaction> getTransactions(TranType type, ExtendedType extendedType,
	                                  LocalDateTime startDateTime, LocalDateTime endDateTime);
}
