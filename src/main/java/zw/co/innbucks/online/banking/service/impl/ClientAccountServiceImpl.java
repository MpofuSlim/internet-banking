package zw.co.innbucks.online.banking.service.impl;

import jakarta.transaction.Transactional;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import zw.co.innbucks.core.dto.AccountDetailsDto;
import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.core.dto.enums.AdditionalDataTag;
import zw.co.innbucks.core.dto.enums.MessageType;
import zw.co.innbucks.core.dto.enums.PaymentTypeDto;
import zw.co.innbucks.core.dto.profile.BalanceInquiryResponse;
import zw.co.innbucks.core.dto.profile.StatementDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.core.util.TransactionUtil;
import zw.co.innbucks.core.util.Util;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;
import zw.co.innbucks.online.banking.repository.ClientAccountRepository;
import zw.co.innbucks.online.banking.service.CacheService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.TransactionService;

import zw.co.innbucks.online.banking.util.ResponseCodes;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static zw.co.innbucks.core.dto.enums.ExtendedTypeDto.FULL_STATEMENT;
import static zw.co.innbucks.core.dto.enums.TransactionTypeDto.ENQUIRY;
import static zw.co.innbucks.core.util.AdditionalDataTags.STATEMENT_END_DATE_TIME;
import static zw.co.innbucks.core.util.AdditionalDataTags.STATEMENT_START_DATE_TIME;
import static zw.co.innbucks.core.util.TransactionUtil.isSuccessful;

@Slf4j
@Service
@Transactional
public class ClientAccountServiceImpl extends AbstractJpaCrudService<ClientAccount> implements ClientAccountService {

	final ClientAccountRepository repository;
	final CacheService            cacheService;
	final SystemSettingService    systemSettingService;
	final TransactionService      transactionService;
	final ClientFeatureService    clientFeatureService;

	public ClientAccountServiceImpl(ClientAccountRepository repository, CacheService cacheService,
	                                SystemSettingService systemSettingService, @Lazy TransactionService transactionService,
	                                ClientFeatureService clientFeatureService) {

		this.repository = repository;
		this.cacheService = cacheService;
		this.systemSettingService = systemSettingService;
		this.transactionService = transactionService;
		this.clientFeatureService = clientFeatureService;
	}

	@Override
	public ClientAccount post(ClientAccount clientAccount) {

		validateAccount(clientAccount);
		return super.post(clientAccount);
	}

	@SneakyThrows
	private void validateAccount(ClientAccount clientAccount) {

		var accountOptional = repository.findFirstByParticipantIdAndAccountNumber(clientAccount.getParticipantId(),
				clientAccount.getAccountNumber());

		if (accountOptional.isPresent()) {
			throw new ValidationException("Account is already linked to the client");
		}
	}

	@Override
	public List<ClientAccount> getClientAccounts(String clientId, boolean excludeReadOnlyAccounts) {

		return excludeReadOnlyAccounts ? repository.findAllByParticipantIdAndReadOnlyAccountIs(clientId, false)
				: repository.findAllByParticipantId(clientId);
	}

	@Override
	//todo cache this request for a minute or so
	public BalanceInquiryResponse getAccountBalance(String clientId, String accountId) {

		var accountOptional = repository.findFirstByParticipantIdAndId(clientId, accountId);

		if (accountOptional.isEmpty()) {
			return BalanceInquiryResponse.builder()
					.responseCode(ResponseCodes.NOT_FOUND)
					.responseDescription("Failed to locate requested account")
					.build();
		}

		return transactionService.getAccountBalance(accountOptional.get());
	}

	@Override
	public StatementDto getAccountStatement(String clientId, String accountId, Optional<LocalDate> startDateOptional,
	                                        Optional<LocalDate> endDateOptional) {

		var accountOptional = getClientAccount(clientId, accountId);

		if (accountOptional.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					String.format("Failed to locate requested accountId: %s", accountId));
		}

		var account = accountOptional.get();
		var startDate = startDateOptional.orElseGet(() -> LocalDate.now().minusDays(7));
		var endDate = endDateOptional.orElseGet(LocalDate::now);
		var startDateTime = startDate.atStartOfDay();
		var endDateTime = endDateOptional.isPresent() ? endDate.atTime(LocalTime.MAX) :
				endDate.minusDays(1).atTime(LocalTime.MAX);
		var referenceKey = String.format("%s:%s:%s", account.getAccountNumber(), startDate, endDate);

		//if end date is not today then check if parameters are cached
		if (!LocalDate.now().isEqual(endDateTime.toLocalDate())) {
			var referenceOptional = cacheService.getStatementReference(referenceKey);
			if (referenceOptional.isPresent()) {
				Optional<StatementDto> optionalStatement = cacheService.getFullStatement(referenceOptional.get());

				if (optionalStatement.isPresent()) {
					return optionalStatement.get();
				} else {
					cacheService.removeStatementReference(referenceKey);
				}
			}
		}

		var request = TransactionDto.builder()
				.sourceAccount(account.getAccountNumber())
				.currency(account.getCurrency())
				.paymentType(PaymentTypeDto.ACCOUNT)
				.messageType(MessageType.REQUEST)
				.reference(TransactionUtil.getStan())
				.transactionType(ENQUIRY)
				.extendedType(FULL_STATEMENT)
				.additionalData(new HashMap<>())
				.build();

		long daysBetween = ChronoUnit.DAYS.between(startDateTime, endDateTime);

		int maxStatementDays = systemSettingService.getMaxStatementDays();
		if (daysBetween > maxStatementDays) {
			endDateTime = startDate.plusDays(maxStatementDays).atTime(LocalTime.MAX);
			log.warn("Invalid statement date range [{} days] provided, defaulting to {} days", daysBetween,
					maxStatementDays);
		}

		request.getAdditionalData().put(STATEMENT_START_DATE_TIME, startDateTime);
		request.getAdditionalData().put(STATEMENT_END_DATE_TIME, endDateTime);

		var response = transactionService.processRequest(request, Optional.empty());

		if (isSuccessful(response)) {

			StatementDto statementResponseDto = Util.fromJsonMap((LinkedHashMap) response.getAdditionalData().
					get(AdditionalDataTag.STATEMENT), StatementDto.class);
			statementResponseDto.setReference(UUID.randomUUID().toString());
			statementResponseDto.setGeneratedDate(LocalDateTime.now());

			//tag the statement with its owner before caching — the download endpoint verifies it
			if (statementResponseDto.getAdditionalData() == null) {
				statementResponseDto.setAdditionalData(new HashMap<>());
			}
			statementResponseDto.getAdditionalData().put(CacheService.STATEMENT_OWNER_TAG, clientId);

			//cache statement data and parameter reference
			cacheService.cacheFullStatement(statementResponseDto.getReference(), statementResponseDto);
			cacheService.cacheStatementReference(referenceKey, statementResponseDto.getReference());
			return statementResponseDto;
		}

		return StatementDto.builder().startDate(startDateTime).endDate(endDateTime).build();
	}

	@Override
	public Optional<ClientAccount> getClientAccount(String clientId, String accountId) {

		return repository.findFirstByParticipantIdAndId(clientId, accountId);
	}

	@Override
	@SneakyThrows
	public AccountDetailsDto getClientAccountDetails(String clientId, String accountId) {

		var accountOptional = repository.findFirstByParticipantIdAndId(clientId, accountId);

		if (accountOptional.isEmpty()) {
			throw new ValidationException("Failed to locate requested account");
		}

		return transactionService.getAccountDetails(accountOptional.get().getAccountNumber(), Optional.ofNullable(accountOptional.get().getCurrency()));
	}

	@Override
	public long getNumberOfAccounts(String client) {

		return repository.countAllByParticipantId(client);
	}

	@SneakyThrows
	@Override
	public void unlinkAccount(String clientId, String accountId) {

		var account = repository.findById(accountId)
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Account not found"));

		if (!account.getParticipantId().equals(clientId)) {
			throw new ValidationException("Account does not belong to this client");
		}

		account.setDeleted(LocalDateTime.now());
		repository.save(account);

		log.info("Account {} unlinked from client {} by {}", accountId, clientId, WebUtil.getUserFullName());
	}

	@Override
	public List<ClientAccount> getCashRequestAccounts(String clientId) {

		return usdCashRequestsEnabled(clientId)
				? repository.findAllCashRequestEligible(clientId, Currency.USD)
				: repository.findAllByParticipantIdAndReadOnlyAccountIs(clientId, true);
	}

	@Override
	public boolean hasCashRequestAccounts(String clientId) {

		return usdCashRequestsEnabled(clientId)
				? repository.existsCashRequestEligible(clientId, Currency.USD)
				: repository.existsByParticipantIdAndReadOnlyAccountIsTrue(clientId);
	}

	@Override
	public boolean isCashRequestEligible(ClientAccount account) {

		// Wallets are excluded from the USD widening — cash requests draw on FCA BANK accounts; a
		// wallet has its own rails. Same wallet test the transfer/payment source pickers use.
		return account.isReadOnlyAccount()
				|| (Currency.USD == account.getCurrency()
						&& !"WALLET".equalsIgnoreCase(account.getAccountType())
						&& usdCashRequestsEnabled(account.getParticipantId()));
	}

	@Override
	public List<ClientAccount> getZimraEligibleAccounts(String participantId) {

		return repository.findAllByParticipantIdAndReadOnlyAccountIs(participantId, false)
				.stream()
				.filter(account -> !"WALLET".equalsIgnoreCase(account.getAccountType()))
				.toList();
	}

	@Override
	public Optional<ClientAccount> getClientAccountByNumber(String participantId, String accountNumber) {

		return repository.findFirstByParticipantIdAndAccountNumber(participantId, accountNumber);
	}

	// Read-only custodial accounts are ALWAYS eligible; the feature only decides whether full-access
	// USD (FCA) accounts join them. Resolved live per call, so a back office toggle — including the
	// revert to custodial-only — bites without a restart.
	private boolean usdCashRequestsEnabled(String clientId) {

		return clientFeatureService.isEnabled(ClientFeature.USD_CASH_REQUESTS, clientId);
	}

	@Override
	public JpaCrudRepository<ClientAccount> getRepository() {

		return repository;
	}
}
