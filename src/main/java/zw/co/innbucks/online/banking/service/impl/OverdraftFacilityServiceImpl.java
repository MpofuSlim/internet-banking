package zw.co.innbucks.online.banking.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.dto.enums.ExtendedTypeDto;
import zw.co.innbucks.core.dto.enums.MessageType;
import zw.co.innbucks.core.dto.enums.TransactionTypeDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.rest.client.BankersRealmClient;
import zw.co.innbucks.core.util.TransactionUtil;
import zw.co.innbucks.core.util.Util;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.OverdraftFacilityDetailsDto;
import zw.co.innbucks.online.banking.domain.model.Invoice;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.service.OverdraftFacilityService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class OverdraftFacilityServiceImpl implements OverdraftFacilityService {

	/** additionalData key — wire contract with bankers-realm-integration. */
	public static final String DETAILS_KEY = "OVERDRAFT_FACILITY_DETAILS";

	private final BankersRealmClient bankClient;
	private final ServiceConfig      serviceConfig;

	@Override
	@SneakyThrows
	public OverdraftFacilityDetailsDto syncSupplierLimit(Participant supplier) {

		var details = OverdraftFacilityDetailsDto.builder()
				.clientId(supplier.getBankClientId())
				.limitId(supplier.getBankLimitId())
				.limitRefNo(supplier.getBankLimitRefNo())
				// caller-supplied facility expiry → p_AddRDLimitClients @ExpiryDate; null lets BR default it
				.expiryDate(supplier.getDiscountingSupplierLimitExpiry() != null
						? supplier.getDiscountingSupplierLimitExpiry().toString() : null)
				.build();

		var request = baseRequest(ExtendedTypeDto.OVERDRAFT_LIMIT, details);
		request.setAmount(toCents(supplier.getDiscountingSupplierLimit()));
		// Invoice-discounting facilities are USD-only for now (single configured limit currency).
		request.setCurrency(Currency.valueOf(serviceConfig.getOverdraftFacilityLimitCurrency()));
		request.setReference(TransactionUtil.getStan());
		request.setNarration(String.format("Invoice discounting facility for %s", supplier.getName()));

		log.info("Syncing supplier limit to BR for participant: {} bankClientId: {} amount: {}",
				supplier.getId(), supplier.getBankClientId(), supplier.getDiscountingSupplierLimit());

		var response = bankClient.postTransaction(request);

		if (!TransactionUtil.isSuccessful(response)) {
			log.error("BR limit sync failed for participant: {} — {} / {}", supplier.getId(),
					response.getResponseCode(), response.getResponseDescription());
			throw new ValidationException(StringUtils.hasText(response.getResponseDescription())
					? response.getResponseDescription()
					: "BankersRealm rejected the limit update");
		}

		return readDetails(response)
				.filter(d -> StringUtils.hasText(d.getLimitId()))
				.orElseThrow(() -> new ValidationException(
						"BankersRealm did not return the facility limit reference"));
	}

	@Override
	public TransactionDto disburse(Invoice invoice, Participant supplier) {

		var chargePercent = upfrontChargePercent(invoice);
		var details = OverdraftFacilityDetailsDto.builder()
				.clientId(supplier.getBankClientId())
				.applicationId(invoice.getExternalReference())
				.loanAccountId(invoice.getLoanAccount())
				.sanctioned(InvoiceDiscountingServiceImpl.BR_STAGE_SANCTIONED
						.equalsIgnoreCase(invoice.getExternalStatus()))
				// the OD bridges the supplier until the debtor pays — its life is the invoice's life
				.expiryDate(invoice.getDueDate().toString())
				// the charge BR deducts at sanction, and the balance we expect it to leave (D4)
				.upfrontChargePercent(chargePercent)
				.expectedNet(expectedNet(invoice.resolveDisbursementAmount(), chargePercent))
				// a RETRY after a failed transfer skips the sanction, so the balance BR already left on the
				// application rides back in — the integration transfers it, and refuses without one
				.availableBalance(invoice.getBankAvailableBalance())
				.approvedLimit(invoice.getBankApprovedLimit())
				.build();

		var request = baseRequest(ExtendedTypeDto.DISBURSEMENT, details);
		request.setAmount(toCents(invoice.resolveDisbursementAmount()));
		request.setCurrency(invoice.getCurrency());
		request.setReference(invoice.getReference());
		request.setDestinationAccount(invoice.getSettlementAccount());
		request.setNarration(String.format("Invoice discounting disbursement %s", invoice.getInvoiceNumber()));

		log.info("Requesting BR disbursement for invoice: {} attempt: {} resume(app: {}, sanctioned: {})",
				invoice.getReference(), invoice.getDisbursementAttempts(),
				invoice.getExternalReference(), details.isSanctioned());

		return bankClient.postTransaction(request);
	}

	@Override
	public Optional<OverdraftFacilityDetailsDto> readDetails(TransactionDto response) {

		if (response == null || response.getAdditionalData() == null) {
			return Optional.empty();
		}
		var raw = response.getAdditionalData().get(DETAILS_KEY);
		if (raw instanceof OverdraftFacilityDetailsDto details) {
			return Optional.of(details);
		}
		// over Feign the payload deserializes as a LinkedHashMap
		if (raw instanceof LinkedHashMap<?, ?> map) {
			return Optional.ofNullable(Util.fromJsonMap((LinkedHashMap) map, OverdraftFacilityDetailsDto.class));
		}
		return Optional.empty();
	}

	private TransactionDto baseRequest(ExtendedTypeDto extendedType, OverdraftFacilityDetailsDto details) {

		var request = new TransactionDto();
		request.setMessageType(MessageType.ADMIN);
		request.setTransactionType(TransactionTypeDto.LOAN);
		request.setExtendedType(extendedType);
		request.setSourceComponent("online-banking");
		request.setAdditionalData(new HashMap<>(Map.of(DETAILS_KEY, details)));
		return request;
	}

	/**
	 * The ONE flat percent BR deducts at sanction, derived from the pricing the supplier was quoted at
	 * submission (discount + fee over the amount, 2 dp). A rate-less invoice (enabled before rates were
	 * mandatory) charges nothing rather than an invented figure.
	 */
	static BigDecimal upfrontChargePercent(Invoice invoice) {

		if (invoice.getAmount() == null || invoice.getAmount().signum() <= 0) {
			return BigDecimal.ZERO;
		}
		var discount = invoice.getDiscountAmount() == null ? BigDecimal.ZERO : invoice.getDiscountAmount();
		var fee = invoice.getFeeAmount() == null ? BigDecimal.ZERO : invoice.getFeeAmount();
		return discount.add(fee)
				.multiply(BigDecimal.valueOf(100))
				.divide(invoice.getAmount(), 2, RoundingMode.HALF_UP);
	}

	/** amount less amount x percent, 2 dp — the figure the supplier was shown as the net. */
	static BigDecimal expectedNet(BigDecimal amount, BigDecimal chargePercent) {

		var charge = amount.multiply(chargePercent)
				.divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
		return amount.subtract(charge).setScale(2, RoundingMode.HALF_UP);
	}

	// TransactionDto.amount rides in cents across the platform; BR divides by 100 at the proc boundary
	private BigDecimal toCents(BigDecimal amount) {
		return amount.multiply(BigDecimal.valueOf(100));
	}
}
