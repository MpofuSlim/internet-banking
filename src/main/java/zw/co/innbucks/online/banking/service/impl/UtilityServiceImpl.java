package zw.co.innbucks.online.banking.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.core.dto.enums.ExtendedTypeDto;
import zw.co.innbucks.core.dto.enums.MessageType;
import zw.co.innbucks.core.dto.enums.TransactionTypeDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.rest.client.UtilityAggregatorClient;
import zw.co.innbucks.online.banking.domain.dto.UtilityInquiryRequest;
import zw.co.innbucks.online.banking.service.UtilityService;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static zw.co.innbucks.core.util.TransactionUtil.getStan;

@Slf4j
@Service
@RequiredArgsConstructor
public class UtilityServiceImpl implements UtilityService {

	static final String ZIMRA_PROVIDER      = "ZIMRA";
	static final String NO_PRODUCT          = "NONE";
	static final String DOMESTIC_TAX_PRODUCT = "DOMESTIC_TAX";

	private final UtilityAggregatorClient utilityAggregatorClient;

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

		return authInquiry(request.getProvider(),
				StringUtils.hasText(request.getProviderProduct()) ? request.getProviderProduct() : NO_PRODUCT,
				request.getDestinationAccount());
	}

	// Its OWN cache entry and key prefix: @Cacheable is proxy-based, so the shared builder below is
	// deliberately private and uncached, and each public entry point caches for itself.
	@Override
	@SneakyThrows
	@Cacheable(value = "utility-inquiry",
			key = "'reg-' + #tin",
			unless = "#result == null || !'000'.equals(#result.responseCode)")
	public TransactionDto verifyTaxpayer(String tin) {

		if (!StringUtils.hasText(tin)) {
			throw new ValidationException("TIN is required");
		}
		return authInquiry(ZIMRA_PROVIDER, NO_PRODUCT, tin.trim());
	}

	@Override
	@SneakyThrows
	public TransactionDto registerTaxpayerAccounts(String tin, List<Map<String, String>> accounts) {

		if (!StringUtils.hasText(tin)) {
			throw new ValidationException("TIN is required");
		}
		if (accounts == null || accounts.isEmpty()) {
			throw new ValidationException("At least one account must be selected");
		}

		var additionalData = new HashMap<String, Object>();
		additionalData.put("ACCOUNTS", accounts);

		var dto = TransactionDto.builder()
				.messageType(MessageType.ADMIN)
				.transactionType(TransactionTypeDto.UTILITY)
				.extendedType(ExtendedTypeDto.SIGN_UP)
				.provider(ZIMRA_PROVIDER)
				.providerProduct(DOMESTIC_TAX_PRODUCT)
				.destinationAccount(tin.trim())
				.reference(getStan())
				.additionalData(additionalData)
				.build();

		log.info("ZIMRA account registration: tin={}, accounts={}", tin.trim(), accounts.size());

		return utilityAggregatorClient.postTransaction(dto);
	}

	/** The AUTH / ACCOUNT_INQUIRY shape both the back-office lookup and the client's verify send. */
	private TransactionDto authInquiry(String provider, String providerProduct, String destinationAccount) {

		var dto = TransactionDto.builder()
				.messageType(MessageType.AUTH)
				.transactionType(TransactionTypeDto.UTILITY)
				.extendedType(ExtendedTypeDto.ACCOUNT_INQUIRY)
				.provider(provider)
				.providerProduct(providerProduct)
				.destinationAccount(destinationAccount)
				.reference(getStan())
				.additionalData(new HashMap<>())
				.build();

		log.info("Utility auth inquiry: provider={}, product={}, destination={}",
				provider, providerProduct, destinationAccount);

		return utilityAggregatorClient.postTransaction(dto);
	}
}
