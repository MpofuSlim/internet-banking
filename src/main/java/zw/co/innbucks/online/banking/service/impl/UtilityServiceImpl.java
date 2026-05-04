package zw.co.innbucks.online.banking.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.core.dto.enums.ExtendedTypeDto;
import zw.co.innbucks.core.dto.enums.MessageType;
import zw.co.innbucks.core.dto.enums.TransactionTypeDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.rest.client.UtilityAggregatorClient;
import zw.co.innbucks.online.banking.domain.dto.UtilityInquiryRequest;
import zw.co.innbucks.online.banking.domain.dto.UtilityRegistrationRequest;
import zw.co.innbucks.online.banking.repository.ClientAccountRepository;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.UtilityService;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

import static zw.co.innbucks.core.util.TransactionUtil.getStan;

@Slf4j
@Service
@RequiredArgsConstructor
public class UtilityServiceImpl implements UtilityService {

	private final UtilityAggregatorClient utilityAggregatorClient;
	private final ParticipantService      participantService;
	private final ClientAccountService    clientAccountService;
	private final ClientAccountRepository clientAccountRepository;

	@Override
	@SneakyThrows
	@Cacheable(value = "utility-inquiry",
			key = "'client-' + #request.provider + '-' + #request.providerProduct + '-' + #request.destinationAccount + '-' + #request.currency",
			unless = "#result == null || !'000'.equals(#result.responseCode)")
	public TransactionDto clientInquiry(UtilityInquiryRequest request) {

		if (!StringUtils.hasText(request.getProvider())) {
			throw new ValidationException("Provider is required");
		}
		if (!StringUtils.hasText(request.getDestinationAccount())) {
			throw new ValidationException("Destination account is required");
		}

		var dto = TransactionDto.builder()
				.messageType(MessageType.REQUEST)
				.transactionType(TransactionTypeDto.UTILITY)
				.extendedType(ExtendedTypeDto.ACCOUNT_INQUIRY)
				.provider(request.getProvider())
				.providerProduct(request.getProviderProduct())
				.destinationAccount(request.getDestinationAccount())
				.currency(request.getCurrency() != null
						? zw.co.innbucks.core.dto.enums.Currency.valueOf(request.getCurrency()) : null)
				.reference(getStan())
				.additionalData(new HashMap<>())
				.build();

		log.info("Utility client inquiry: provider={}, product={}, destination={}",
				request.getProvider(), request.getProviderProduct(), request.getDestinationAccount());

		return utilityAggregatorClient.postTransaction(dto);
	}

	@Override
	@SneakyThrows
	@Cacheable(value = "utility-inquiry",
			key = "'bo-' + #request.provider + '-' + #request.providerProduct + '-' + #request.destinationAccount",
			unless = "#result == null || !'000'.equals(#result.responseCode)")
	public TransactionDto backOfficeInquiry(UtilityInquiryRequest request) {

		if (!StringUtils.hasText(request.getProvider())) {
			throw new ValidationException("Provider is required");
		}
		if (!StringUtils.hasText(request.getDestinationAccount())) {
			throw new ValidationException("Destination account is required");
		}

		var dto = TransactionDto.builder()
				.messageType(MessageType.AUTH)
				.transactionType(TransactionTypeDto.UTILITY)
				.extendedType(ExtendedTypeDto.ACCOUNT_INQUIRY)
				.provider(request.getProvider())
				.providerProduct(StringUtils.hasText(request.getProviderProduct())
						? request.getProviderProduct() : "NONE")
				.destinationAccount(request.getDestinationAccount())
				.reference(getStan())
				.additionalData(new HashMap<>())
				.build();

		log.info("Utility back-office inquiry: provider={}, product={}, destination={}",
				request.getProvider(), request.getProviderProduct(), request.getDestinationAccount());

		return utilityAggregatorClient.postTransaction(dto);
	}

	@Override
	@SneakyThrows
	@Transactional
	public TransactionDto registerAccounts(UtilityRegistrationRequest request) {

		var participantId = request.getParticipantId();

		if (!StringUtils.hasText(request.getProvider())) {
			throw new ValidationException("Provider is required");
		}
		if (!StringUtils.hasText(request.getDestinationAccount())) {
			throw new ValidationException("TIN is required");
		}
		if (!StringUtils.hasText(participantId)) {
			throw new ValidationException("Client is required");
		}
		if (request.getAccountIds() == null || request.getAccountIds().isEmpty()) {
			throw new ValidationException("At least one account must be selected");
		}

		var participant = participantService.get(participantId)
				.orElseThrow(() -> new ValidationException("Client not found"));

		// Resolve account IDs to account details for the provider API call
		var providerAccounts = new ArrayList<Map<String, String>>();
		var resolvedAccounts = new ArrayList<zw.co.innbucks.online.banking.domain.model.ClientAccount>();

		for (var accountId : request.getAccountIds()) {
			var account = clientAccountService.get(accountId)
					.orElseThrow(() -> new ValidationException("Account not found"));

			if (!account.getParticipantId().equals(participantId)) {
				throw new ValidationException("Account does not belong to this client");
			}

			providerAccounts.add(Map.of(
					"accountNumber", account.getAccountNumber(),
					"currency", account.getCurrency() != null ? account.getCurrency().name() : ""));
			resolvedAccounts.add(account);
		}

		// Build provider request
		var additionalData = new HashMap<String, Object>();
		additionalData.put("ACCOUNTS", providerAccounts);

		var dto = TransactionDto.builder()
				.messageType(MessageType.ADMIN)
				.transactionType(TransactionTypeDto.UTILITY)
				.extendedType(ExtendedTypeDto.SIGN_UP)
				.provider(request.getProvider())
				.providerProduct(StringUtils.hasText(request.getProviderProduct())
						? request.getProviderProduct() : "DOMESTIC_TAX")
				.destinationAccount(request.getDestinationAccount())
				.reference(getStan())
				.additionalData(additionalData)
				.build();

		log.info("Utility account registration: provider={}, destination={}, accounts={}",
				request.getProvider(), request.getDestinationAccount(), resolvedAccounts.size());

		var response = utilityAggregatorClient.postTransaction(dto);

		if (!"000".equals(response.getResponseCode())) {
			return response;
		}

		// On success: save TIN and taxpayer name on participant
		participant.setTin(request.getDestinationAccount());

		var responseData = response.getAdditionalData();
		if (responseData != null && responseData.containsKey("BILL_DETAILS")) {
			participant.setTaxpayerName((String) responseData.get("BILL_DETAILS"));
		}

		participantService.put(participant);

		// Unregister all existing accounts, then register the new selection
		var existingRegistered = clientAccountRepository.findAllByParticipantIdAndZimraTaxAccountTrue(participantId);
		for (var existing : existingRegistered) {
			existing.setZimraTaxAccount(false);
			clientAccountService.put(existing);
		}

		for (var account : resolvedAccounts) {
			account.setZimraTaxAccount(true);
			clientAccountService.put(account);
		}

		log.info("Registered {} accounts with {} for client {}",
				resolvedAccounts.size(), request.getProvider(), participantId);

		return response;
	}
}
