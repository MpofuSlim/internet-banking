package zw.co.innbucks.online.banking.util;

import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.model.Transaction;

/**
 * The utility-payment twin of {@link WalletLegOutcome}: whether a utility (bill) payment is being held because
 * its outcome is unknown. utility-aggregator answers {@link WalletLegOutcome#IN_PROGRESS_CODE} when the provider
 * has not confirmed a payment AFTER the customer was debited; our own read timeout reads the same. Such a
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

	private UtilityPaymentOutcome() {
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
