package zw.co.innbucks.online.banking.domain.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.domain.enums.DebitMode;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.util.HeldWalletState;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * One row of the back-office "Unconfirmed payments" queue — a held wallet line, a held utility payment or a held
 * single-request transfer — and the answer to a hand settle. A non-null {@code state} means the payment is
 * (still) held: a wallet debit confirmed by hand whose bank credit then got no answer comes back held, now
 * awaiting the bank, and a bank debit confirmed by hand whose wallet credit got none, awaiting the wallet.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HeldWalletTransferDto {

	private String          id;
	private String          reference;
	/** When the dispatch left the line held (its processed stamp); the last write when that is missing. */
	private LocalDateTime   heldSince;
	private String          clientId;
	private String          clientName;
	private ExtendedType    extendedType;
	/** The biller account on a utility payment (a TIN, an assessment number, a mobile number). */
	private String          beneficiaryAccount;
	private String          beneficiaryName;
	/** A utility payment's provider and product (null on a wallet line), so the screen can name the payment. */
	private String          provider;
	private String          providerProduct;
	private BigDecimal      amount;
	private Currency        currency;
	private TranStatus      status;
	private String          responseCode;
	private HeldWalletState state;
	private String          stateLabel;
	private int             enquiryAttempts;
	/**
	 * Funded by a batch's single bulk debit. A declined wallet credit on such a line is not refunded
	 * automatically (bulk debit reversals are disabled) — the officer must be told before choosing.
	 */
	private boolean         bulkDebit;
	/**
	 * The enquiry job is still asking about it: no hand settle until it stops, or an officer can decline a
	 * payment that the job then finds was made.
	 */
	private boolean         checkingAutomatically;
	/**
	 * On a queue row: a wallet-to-bank whose bank credit turns out not to have happened will have its wallet
	 * debit given back automatically (service-config.wallet-debit-reversal-enabled; never a bulk line), so the
	 * screen can say which it is before the officer chooses. On the answer to a settle: a refund IS on its way.
	 * False means the refund is a person's to make.
	 */
	private boolean         walletRefundAutomatic;
	/**
	 * Money the BANK holds is given back by itself. On a queue row: this is a batch entry whose share of the
	 * batch's single debit will be handed back if it is settled as not paid (service-config.bulk-entry-refund-
	 * enabled). On the answer to a settle: a refund IS on its way — that share, or the bank debit of a
	 * bank-to-wallet whose wallet credit was refused after the debit was confirmed by hand. False means the
	 * refund is a person's to make.
	 */
	private boolean         bankRefundAutomatic;
	/**
	 * Only on the answer to a settle: the second step was sent and REFUSED with an answer that does not show
	 * whether it happened (one that is on no refund list). Nothing is refunded automatically, and the customer is
	 * owed a refund only if the other side's records show the money did not arrive — so the screen must say
	 * "check first", never "owed".
	 */
	private boolean         refundToCheckFirst;
	/**
	 * One occurrence of a standing order. Its schedule moved on when it was held — a retry would have been a second
	 * payment — so if it is now settled as NOT paid, nothing pays it again: the officer must be told before choosing.
	 */
	private boolean         standingOrder;

	public static HeldWalletTransferDto from(Transaction line, String clientName, boolean checkingAutomatically) {
		var state = HeldWalletState.of(line);
		return HeldWalletTransferDto.builder()
				.id(line.getId())
				.reference(line.getReference())
				.heldSince(line.getProcessed() != null ? line.getProcessed() : line.getUpdated())
				.clientId(line.getClientId())
				.clientName(clientName)
				.extendedType(line.getExtendedType())
				.beneficiaryAccount(line.getBeneficiaryAccount())
				.beneficiaryName(line.getBeneficiaryName())
				.provider(line.getProvider())
				.providerProduct(line.getProviderProduct())
				.amount(line.getAmount())
				.currency(line.getCurrency())
				.status(line.getStatus())
				.responseCode(line.getResponseCode())
				.state(state)
				.stateLabel(state == null ? null : state.getLabel())
				.enquiryAttempts(line.getReconciliationAttempts())
				.bulkDebit(DebitMode.BULK == line.getDebitMode())
				.standingOrder(line.getStandingOrderId() != null && !line.getStandingOrderId().isBlank())
				.checkingAutomatically(checkingAutomatically)
				.build();
	}
}
