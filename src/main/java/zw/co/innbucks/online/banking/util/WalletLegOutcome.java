package zw.co.innbucks.online.banking.util;

import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.Transaction;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.UnknownHostException;
import java.util.Objects;

/**
 * Answers whether a leg sent upstream has an UNKNOWN outcome — the money may or may not have moved — and
 * whether a transaction is being held for that reason. A line in that state is neither paid nor failed:
 * declaring it failed invites a re-upload, a retry or a refund on top of a payment that may have landed.
 *
 * <p>A held line's life (TransactionService.settleHeldWalletLeg; every write is a guarded UPDATE in
 * TransactionRepository that lands only while the line is still held):
 * <ul>
 *   <li><b>Held</b> — PROCESSING + {@code 009}. With the wallet platform's consent id in
 *       {@code upstreamReference} when it answered "in progress"; none when our call timed out, and such a
 *       line is never enquired (nothing identifies one line of a bulk batch) — back office settles it.</li>
 *   <li><b>Bank-to-wallet</b> — paid: COMPLETED {@code 000}. Declined: COMPLETED {@code 006}, with the bank
 *       debit's reversal row (bulk: ABORTED, refunded by hand) written in the same transaction.</li>
 *   <li><b>Bank-to-wallet whose BANK DEBIT got no answer</b> — held with our own mark on the debit (debit code
 *       {@code 009}), the wallet credit not sent. Only back office settles it, against the bank: not debited,
 *       COMPLETED {@code 006}, nothing moved. Debited: the debit is recorded and the wallet credit is sent once;
 *       its answer settles the line as a dispatch's would, and no answer leaves it held as above.</li>
 *   <li><b>Wallet-to-bank</b> — declined: COMPLETED {@code 006}, nothing moved. Paid: the wallet debit is
 *       recorded and the line CLAIMED for its bank credit (still held, credit code {@code 009}); the credit is
 *       sent once and its answer settles the line. A credit that got no answer stays claimed, is never
 *       re-sent, and only back office settles it: paid {@code 000}, or {@code 006} — the wallet was debited,
 *       the customer is owed a manual refund.</li>
 * </ul>
 */
public final class WalletLegOutcome {

	private WalletLegOutcome() {
	}

	/**
	 * The wallet platform's "still being processed" code — utility-aggregator's too (UtilityPaymentOutcome, the
	 * held utility payment). The repository's held-line queries spell the same literal in JPQL/SQL and MUST
	 * match it.
	 */
	public static final String IN_PROGRESS_CODE = "009";

	/**
	 * The bank-credit description this side writes with credit code {@link #IN_PROGRESS_CODE} when it has sent
	 * (or is about to send) a wallet-to-bank's bank credit and has no answer. It is what tells our own mark from
	 * the bank answering "009" itself, which is an ordinary answer. The repository's claim writes the same text.
	 */
	public static final String BANK_CREDIT_IN_PROGRESS_DESCRIPTION = "Bank credit in progress";

	/**
	 * The bank-debit description this side writes with debit code {@link #IN_PROGRESS_CODE} when it has sent a
	 * bank-to-wallet's bank debit and has no answer — the debit's twin of
	 * {@link #BANK_CREDIT_IN_PROGRESS_DESCRIPTION}, and for the same reason: the bank answering "009" itself is
	 * an ordinary answer, and ends the transfer.
	 */
	public static final String BANK_DEBIT_IN_PROGRESS_DESCRIPTION = "Bank debit in progress";

	/**
	 * Did the wallet platform answer "still being processed"? Only three-character {@code "009"}, and only from
	 * a wallet platform build that has moved its missing-configuration answer off it: before that build,
	 * "still being processed" is {@code "002"} (not held) and {@code "009"} means missing configuration — which
	 * this would hold. {@code "096"} is a definitive answer, not this.
	 */
	public static boolean isInProgress(String responseCode) {
		return IN_PROGRESS_CODE.equals(responseCode);
	}

	/**
	 * Could this failure have left the request with the upstream?
	 *
	 * <p>Feign wraps BOTH "never connected" and "connected, then no reply" in the same
	 * RetryableException, but they are opposite outcomes for the customer. A read timeout is
	 * AMBIGUOUS — the upstream may have moved the money — so the transfer must be held until its outcome
	 * is known. A connection that was never established (no instance registered, unknown host, refused)
	 * means the request never left this service: nothing is in flight, so the transfer is a definitive
	 * failure. Defaults to {@code true} (ambiguous) for any cause we do not recognise — wrongly holding a
	 * dead transfer is recoverable; wrongly declaring a live one failed is not.
	 */
	public static boolean mayHaveLeft(Throwable e) {
		for (Throwable cause = e; Objects.nonNull(cause); cause = cause.getCause()) {
			if (cause instanceof UnknownHostException || cause instanceof ConnectException
					|| cause instanceof NoRouteToHostException) {
				return false;
			}
			if (cause == cause.getCause()) {                          // self-referential cause: stop
				break;
			}
		}
		return true;
	}

	/**
	 * Is this transaction held awaiting a wallet outcome? A wallet-crossing line left PROCESSING with an
	 * in-progress code. PROCESSING alone is not enough — it is also an ordinary dispatch in flight or a
	 * row a crash left behind — but neither of those carries an in-progress code: the dispatch writes the
	 * row's response code only after the legs return, and nothing earlier in a transfer's life (initiation,
	 * approval, account verification) writes "002" or "009" on a row that then goes on to be dispatched.
	 * A ZIPIT in flight on "009" is excluded by type: it is the reconciliation poller's, not this.
	 */
	public static boolean isHeld(Transaction transaction) {
		return transaction != null
				&& TranStatus.PROCESSING == transaction.getStatus()
				&& (ExtendedType.BANK_TO_WALLET == transaction.getExtendedType()
						|| ExtendedType.WALLET_TO_BANK == transaction.getExtendedType())
				&& isInProgress(transaction.getResponseCode());
	}
}
