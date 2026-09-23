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
import zw.co.innbucks.online.banking.domain.enums.DisbursementStage;
import zw.co.innbucks.online.banking.domain.model.Invoice;
import zw.co.innbucks.online.banking.domain.model.InvoiceDiscountingFacility;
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
	public OverdraftFacilityDetailsDto syncSupplierLimit(Participant supplier, InvoiceDiscountingFacility facility) {

		var details = OverdraftFacilityDetailsDto.builder()
				.clientId(facility.getBankClientId())
				.limitId(facility.getBankLimitId())
				.limitRefNo(facility.getBankLimitRefNo())
				// caller-supplied facility expiry → p_AddRDLimitClients @ExpiryDate; null lets BR default it
				.expiryDate(facility.getSupplierLimitExpiry() != null
						? facility.getSupplierLimitExpiry().toString() : null)
				.build();

		var request = baseRequest(ExtendedTypeDto.OVERDRAFT_LIMIT, details);
		request.setAmount(toCents(facility.getSupplierLimit()));
		// Invoice-discounting facilities are USD-only for now (single configured limit currency).
		request.setCurrency(Currency.valueOf(serviceConfig.getOverdraftFacilityLimitCurrency()));
		request.setReference(TransactionUtil.getStan());
		request.setNarration(String.format("Invoice discounting facility for %s", supplier.getName()));

		log.info("Syncing supplier limit to BR for participant: {} bankClientId: {} amount: {}",
				supplier.getId(), facility.getBankClientId(), facility.getSupplierLimit());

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
	public TransactionDto disburse(Invoice invoice, InvoiceDiscountingFacility supplierFacility) {

		var chargePercent = upfrontChargePercent(invoice);
		var sanctioned = invoice.getDisbursementStage() == DisbursementStage.SANCTIONED;
		// The net the integration must see before it transfers. On a FIRST attempt it is the quote
		// (the guard against a bank charge that differs from what the supplier was shown). On a
		// RESUMED chain the sanction has already happened and was accepted: the figure to match is
		// the net the bank actually returned, not a quote recomputed today — a rounding change to the
		// percent (2 dp → 4 dp, 2026-09-22) would otherwise make every in-flight retry disagree with
		// its own sanction by cents and be refused for ever.
		var sanctionedNet = sanctioned ? invoice.resolveBankNet() : null;
		var details = OverdraftFacilityDetailsDto.builder()
				.clientId(supplierFacility.getBankClientId())
				.applicationId(invoice.getBankApplicationId())
				.loanAccountId(invoice.getLoanAccount())
				.sanctioned(sanctioned)
				// the OD bridges the supplier until the debtor pays — its life is the invoice's life
				.expiryDate(invoice.getDueDate().toString())
				// the charge BR deducts at sanction, and the balance we expect it to leave (D4)
				.upfrontChargePercent(chargePercent)
				.expectedNet(sanctionedNet != null ? sanctionedNet
						: expectedNet(invoice.resolveDisbursementAmount(), chargePercent))
				// a RETRY after a failed transfer skips the sanction, so the sanction's read-back rides back
				// in — the integration pays the net it is given (v3), else the balance (v2), and refuses
				// without either. The net MUST travel: v3 returns the balance as 0.00, and a retry carrying
				// only that was refused as "bank balance differs from the quoted charge" (2026-09-22).
				.availableBalance(invoice.getBankAvailableBalance())
				.approvedLimit(invoice.getBankApprovedLimit())
				.chargeAmount(invoice.getBankChargeAmount())
				.netDisbursementAmount(invoice.resolveBankNet())
				.build();

		var request = baseRequest(ExtendedTypeDto.DISBURSEMENT, details);
		request.setAmount(toCents(invoice.resolveDisbursementAmount()));
		request.setCurrency(invoice.getCurrency());
		request.setReference(invoice.getReference());
		request.setDestinationAccount(invoice.getSettlementAccount());
		request.setNarration(String.format("Invoice discounting disbursement %s", invoice.getInvoiceNumber()));

		log.info("Requesting BR disbursement for invoice: {} attempt: {} resume(app: {}, sanctioned: {})",
				invoice.getReference(), invoice.getDisbursementAttempts(),
				invoice.getBankApplicationId(), details.isSanctioned());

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

	// BR's @UpfrontPecent takes up to four decimals (Dickson via the user, 2026-09-22 — the proc's
	// declared scale is not in our hands, so the first live payout after this change must show a
	// 4-dp charge; a proc that silently rounds to 2 dp would make BR-int's ±0.01 net guard refuse every
	// new disbursement whose percent is not 2-dp-exact). At two decimals the charge the bank applied
	// could differ from the quote by cents (5,000 over 60 days: 4.4726 % quoted, 4.47 % sent, 223.50
	// charged against 223.63 estimated); at four the two agree to the cent on any invoice under
	// USD 20,000 and to within a cent well beyond that.
	private static final int CHARGE_PERCENT_SCALE = 4;

	/**
	 * The ONE flat percent BR deducts at sanction, derived from the pricing the supplier was quoted at
	 * submission (discount + fee over the amount, {@value #CHARGE_PERCENT_SCALE} dp). A rate-less invoice
	 * (enabled before rates were mandatory) charges nothing rather than an invented figure.
	 */
	static BigDecimal upfrontChargePercent(Invoice invoice) {

		if (invoice.getAmount() == null || invoice.getAmount().signum() <= 0) {
			return BigDecimal.ZERO;
		}
		var discount = invoice.getDiscountAmount() == null ? BigDecimal.ZERO : invoice.getDiscountAmount();
		var fee = invoice.getFeeAmount() == null ? BigDecimal.ZERO : invoice.getFeeAmount();
		return discount.add(fee)
				.multiply(BigDecimal.valueOf(100))
				.divide(invoice.getAmount(), CHARGE_PERCENT_SCALE, RoundingMode.HALF_UP);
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
