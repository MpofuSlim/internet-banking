package zw.co.innbucks.online.banking.util;

import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.model.Transaction;

/**
 * The utility-payment twin of {@link WalletLegOutcome}: whether a utility (bill) payment is being held because
 * its outcome is unknown. utility-aggregator answers {@link WalletLegOutcome#IN_PROGRESS_CODE} when the provider
 * has not confirmed a payment AFTER the customer was debited, and {@link #UNKNOWN_OUTCOME_CODE} when it does not
 * know; our own read timeout reads the same. All three are stored as {@code 009}. Such a
 * payment is neither paid nor failed — calling it failed is what makes a customer pay a second time.
 *
 * <p>A held payment's life (TransactionService.reconcileHeldUtilityPayment / settleHeldWalletLegByHand; every
 * write is a guarded UPDATE in TransactionRepository that lands only while the payment is still held):
 * <ul>
 *   <li><b>Held</b> — PROCESSING + {@code 009}. The aggregator's reference on that reply is the DEBIT's, so it
 *       is kept in {@code debitReference}; {@code upstreamReference} is the provider's receipt and stays empty
 *       until a {@code 000} supplies one.</li>
 *   <li><b>Enquired</b> — the payment is asked about, never re-posted (UtilityPaymentVerdict maps the answer).
 *       Paid: COMPLETED {@code 000}. Never recorded: ERROR {@code 025}. Declined: COMPLETED with the code.</li>
 *   <li><b>By hand</b> — what the enquiry cannot settle (its cap, a repeated {@code 096}) back office settles:
 *       COMPLETED {@code 000} or {@code 006}. The aggregator is never called.</li>
 * </ul>
 */
public final class UtilityPaymentOutcome {

	/**
	 * The aggregator's "outcome unknown": its own call may have timed out after the customer was debited. On a
	 * status enquiry it is UtilityPaymentVerdict.UNRESOLVED.
	 */
	public static final String UNKNOWN_OUTCOME_CODE = "096";

	private UtilityPaymentOutcome() {
	}

	/**
	 * Does the aggregator's answer to the payment itself hold it? {@code 009} (the provider has not confirmed)
	 * and {@code 096} (the aggregator does not know): either way the customer may have paid, so calling it failed
	 * invites a second payment. Every other answer is final.
	 */
	public static boolean holdsOnDispatch(String responseCode) {
		return WalletLegOutcome.isInProgress(responseCode) || UNKNOWN_OUTCOME_CODE.equals(responseCode);
	}

	/**
	 * Is this a utility payment held awaiting its outcome? The repository's twin is
	 * TransactionRepository.HELD_UTILITY_PAYMENT and MUST match it. Nothing before the dispatch writes
	 * {@code 009} on a payment, so PROCESSING with that code is never an ordinary dispatch in flight.
	 */
	public static boolean isHeld(Transaction transaction) {
		return transaction != null
				&& TranStatus.PROCESSING == transaction.getStatus()
				&& TranType.UTILITY == transaction.getType()
				&& WalletLegOutcome.isInProgress(transaction.getResponseCode());
	}
}
