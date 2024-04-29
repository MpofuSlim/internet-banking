package zw.co.innbucks.web.banking.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import zw.co.innbucks.core.dto.AccountDetailsDto;
import zw.co.innbucks.core.dto.BalanceDto;
import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.core.dto.enums.AdditionalDataTag;
import zw.co.innbucks.core.dto.enums.MessageType;
import zw.co.innbucks.core.dto.enums.PaymentTypeDto;
import zw.co.innbucks.core.dto.enums.TransactionTypeDto;
import zw.co.innbucks.core.dto.profile.BalanceInquiryResponse;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.core.rest.client.BankersRealmClient;
import zw.co.innbucks.core.util.TransactionUtil;
import zw.co.innbucks.core.util.Util;
import zw.co.innbucks.web.banking.domain.model.ClientAccount;
import zw.co.innbucks.web.banking.domain.model.Transaction;
import zw.co.innbucks.web.banking.repository.TransactionRepository;

import java.util.HashMap;
import java.util.LinkedHashMap;

import static zw.co.innbucks.core.util.TransactionUtil.isSuccessful;

@Slf4j
@Service
@RequiredArgsConstructor
public class TransactionServiceImpl extends AbstractJpaCrudService<Transaction> implements TransactionService {

	final BankersRealmClient    bankersRealmClient;
	final TransactionRepository transactionRepository;

	@Override
	public AccountDetailsDto getAccountDetails(String accountNumber) {

		var tranRequest = TransactionDto.builder()
				.sourceAccount(accountNumber)
				.paymentType(PaymentTypeDto.ACCOUNT)
				.messageType(MessageType.REQUEST)
				.reference(TransactionUtil.getStan())
				.transactionType(TransactionTypeDto.ACCOUNT_ENQUIRY)
				.additionalData(new HashMap<>())
				.build();

		var tranResponse = bankersRealmClient.postTransaction(tranRequest);

		if (isSuccessful(tranResponse)) {
			return Util.fromJsonMap((LinkedHashMap) tranResponse.getAdditionalData().
					get(AdditionalDataTag.ACCOUNT_DETAIL), AccountDetailsDto.class);
		}

		return null;
	}

	@Override
	public BalanceInquiryResponse getAccountBalance(ClientAccount clientAccount) {

		var tranRequest = TransactionDto.builder()
				.paymentType(PaymentTypeDto.ACCOUNT)
				.sourceAccount(clientAccount.getAccountNumber())
				.currency(clientAccount.getCurrency())
				.messageType(MessageType.REQUEST)
				.reference(TransactionUtil.getStan())
				.transactionType(TransactionTypeDto.BALANCE_ENQUIRY)
				.additionalData(new HashMap<>())
				.build();

		var tranResponse = bankersRealmClient.postTransaction(tranRequest);

		if (isSuccessful(tranResponse)) {

			BalanceDto balanceDto =
					Util.fromJsonMap((LinkedHashMap) tranResponse.getAdditionalData().
							get(AdditionalDataTag.BALANCE), BalanceDto.class);

			balanceDto.setAvailableBalance(TransactionUtil.getAmountInMajorCurrency(balanceDto.getAvailableBalance()));
			balanceDto.setLedgerBalance(TransactionUtil.getAmountInMajorCurrency(balanceDto.getLedgerBalance()));

			return BalanceInquiryResponse.builder()
					.responseCode("00")
					.responseDescription("Approved or completed successfully")
					.reference(tranResponse.getUpstreamReference())
					.balance(balanceDto)
					.build();
		}

		return BalanceInquiryResponse.builder().responseCode("02").responseCode("Request failed").build();
	}

	@Override
	public JpaCrudRepository<Transaction> getRepository() {

		return transactionRepository;
	}
}
