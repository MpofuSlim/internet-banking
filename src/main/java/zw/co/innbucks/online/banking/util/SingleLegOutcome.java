package zw.co.innbucks.online.banking.util;

import feign.FeignException;
import zw.co.innbucks.core.util.TransactionUtil;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.model.Transaction;

import java.net.SocketTimeoutException;
import java.net.URI;
import java.util.Locale;
import java.util.Set;

/**
 * The single-request twin of {@link WalletLegOutcome}: whether a transfer that is ONE request to one upstream —
 * an internal or own-account transfer, or an RTGS debit — is being held because that request may have left
 * and was never answered. The bank (or, for a wallet-sourced one, the wallet platform) may have moved the
 * money, so the transfer is neither paid nor failed: calling it failed is what makes a customer send it again,
 * a batch re-upload pay a beneficiary twice, and a standing order retry a payment that already went.
 *
 * <p>A held transfer's life (TransactionService.settleHeldWalletLegByHand; every write is a guarded UPDATE in
 * TransactionRepository that lands only while the transfer is still held):
 * <ul>
 *   <li><b>Held</b> — PROCESSING + {@code 009}, stamped {@code processed}. Only when the request may have been
 *       carried out ({@link #mayHaveExecuted}) while its answer was being awaited: one that provably never left
 *       is still an ordinary failure, and so is anything that went wrong before it was sent.</li>
 *   <li><b>By hand</b> — nothing asks the upstream afterwards (the bank is never enquired, and a re-send is a
 *       second payment), so back office settles it on Unconfirmed Payments against the bank's or the wallet
 *       platform's own records: paid COMPLETED {@code 000} (an RTGS then gets its notice queued, as on any
 *       successful RTGS); not paid COMPLETED {@code 006} — nothing moved, nothing to refund.</li>
 * </ul>
 */
public final class SingleLegOutcome {

	private SingleLegOutcome() {
	}

	/**
	 * The transfers that are one request to one upstream. A wallet crossing is two legs (WalletLegOutcome), a
	 * ZIPIT is settled by its own reconciliation poller, a telegraphic transfer is never sent from here and a
	 * utility payment is UtilityPaymentOutcome's. The repository's held-transfer query spells the same three
	 * names in JPQL and MUST match them.
	 */
	private static final Set<ExtendedType> SINGLE_LEG_TYPES =
			Set.of(ExtendedType.INTERNAL, ExtendedType.OWN_ACCOUNT, ExtendedType.RTGS);

	/** Is this a transfer that is dispatched as one request — the only kind this class ever holds? */
	public static boolean appliesTo(Transaction transaction) {
		return transaction != null
				&& TranType.TRANSFER == transaction.getType()
				&& transaction.getExtendedType() != null
				&& SINGLE_LEG_TYPES.contains(transaction.getExtendedType());
	}

	/**
	 * Is this transfer held awaiting its outcome? The repository's twin is
	 * TransactionRepository.HELD_SINGLE_LEG and MUST match it. PROCESSING alone is an ordinary dispatch in
	 * flight (or a row a crash left behind); neither is stamped {@code processed}, which the dispatch writes
	 * only once the upstream's answer — or its non-answer — is in. A bank that ANSWERS {@code 009} leaves the
	 * transfer COMPLETED with that code, as ever: that is an answer, not this.
	 */
	public static boolean isHeld(Transaction transaction) {
		return appliesTo(transaction)
				&& TranStatus.PROCESSING == transaction.getStatus()
				&& WalletLegOutcome.isInProgress(transaction.getResponseCode())
				&& transaction.getProcessed() != null;
	}

	/** What Spring Cloud's load balancer answers, as a 503 of its own making, when a service has no instance. */
	private static final String NO_INSTANCE_TO_CALL = "Load balancer does not contain an instance for the service ";

	/**
	 * Could the upstream have carried the request out? {@link WalletLegOutcome#mayHaveLeft}, minus two failures
	 * it counts as ambiguous although they provably happen before a single byte of the request is written:
	 * <ul>
	 *   <li>a connection that TIMED OUT being opened (as opposed to one that was refused, which it knows) — a
	 *       dead instance still in the registry answers nothing at all;</li>
	 *   <li>the load balancer's own 503 for a service with no instance to call.</li>
	 * </ul>
	 * Both are what a restart of the upstream looks like from here. Nothing asks the bank about a held transfer
	 * afterwards, so each one held is a row a person must settle; holding transfers that cannot have moved would
	 * fill that queue for nothing during every such restart. Everything else stays ambiguous, a 5xx or 4xx reply
	 * from the upstream itself included: it received the request, and what it did with it is not known.
	 */
	public static boolean mayHaveExecuted(Throwable e) {
		if (!WalletLegOutcome.mayHaveLeft(e)) {
			return false;
		}
		for (Throwable cause = e; cause != null; cause = cause.getCause()) {
			if (connectionTimedOutBeingOpened(cause) || noInstanceToCall(cause)) {
				return false;
			}
			if (cause == cause.getCause()) {                          // self-referential cause: stop
				break;
			}
		}
		return true;
	}

	// "Connect timed out" (the JDK client), "connect timed out" (OkHttp) and Apache's ConnectTimeoutException.
	// A READ timeout — the request was written and no reply came — says "Read timed out" and is not this.
	private static boolean connectionTimedOutBeingOpened(Throwable cause) {
		if ("ConnectTimeoutException".equals(cause.getClass().getSimpleName())) {
			return true;
		}
		return cause instanceof SocketTimeoutException && cause.getMessage() != null
				&& cause.getMessage().toLowerCase(Locale.ROOT).contains("connect");
	}

	// Only the load balancer's own answer about the very service that was called: the same words relayed from
	// further down the line would be about another service, by an upstream that did receive the request.
	private static boolean noInstanceToCall(Throwable cause) {
		if (!(cause instanceof FeignException reply) || reply.status() != 503 || !reply.hasRequest()) {
			return false;
		}
		try {
			var service = URI.create(reply.request().url()).getHost();
			return service != null && (NO_INSTANCE_TO_CALL + service).equals(reply.contentUTF8().trim());
		} catch (RuntimeException unreadable) {
			return false;
		}
	}

	/**
	 * Which upstream the request went to, and so whose records hold the answer: the wallet platform for an
	 * internal transfer or an RTGS paid FROM a wallet, the bank for everything else. The same test the dispatch
	 * routes on (TransactionServiceImpl.processRequest) — an own-account transfer always goes to the bank.
	 */
	public static boolean sentToWallet(Transaction transaction) {
		return appliesTo(transaction)
				&& ExtendedType.OWN_ACCOUNT != transaction.getExtendedType()
				&& TransactionUtil.isWalletAccount(transaction.getSourceAccount());
	}
}
