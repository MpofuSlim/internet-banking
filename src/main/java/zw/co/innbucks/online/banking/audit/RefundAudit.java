package zw.co.innbucks.online.banking.audit;

import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.SafType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.SafTransaction;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.util.ResponseCodes;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.function.Supplier;

/**
 * What becomes of the money a FAILED payment had already taken: the first leg of a bank-to-wallet or
 * wallet-to-bank transfer, or a batch entry's share of its batch's single debit.
 *
 * <p>Every record here is about the PAYMENT — resource "Transaction", the payment's own id — so that a
 * payment's trail reads through to the end: initiated, approved, failed, and then whether its money came back.
 * There are four, and a payment gets the ones that apply to it:
 * <ul>
 *   <li>{@link AuditAction#TRANSACTION_REFUND_QUEUED} — the system queued the refund (a reversal row is waiting
 *       to be sent). With the result FAILURE it is the attempt to queue it that failed: the row could not be
 *       written, and the reason says what happens next;</li>
 *   <li>{@link AuditAction#TRANSACTION_REFUND_NOT_AUTOMATIC} — nothing gives the money back by itself. It is
 *       back office's, and the reason says what to check first;</li>
 *   <li>{@link AuditAction#TRANSACTION_REFUND_COMPLETED} — the queued refund was made;</li>
 *   <li>{@link AuditAction#TRANSACTION_REFUND_FAILED} — the queued refund ended and this system did not see the
 *       money go back. The reason says what to check: an upstream that answers "already reversed" has given it
 *       back, and a refund made by hand on top of that pays twice.</li>
 * </ul>
 *
 * <p>The reasons never say more than is known. "Owed a manual refund" is written only where the second leg is
 * known not to have happened; everywhere else the record says what to CHECK first. The reasons of
 * {@link #notAutomatic} and {@link #couldNotBeQueued} are the caller's, which is where that is known.
 *
 * <p>These build the events; whoever holds the fact publishes them (AuditEventPublisher). The decision is the
 * system's own, on its own rules, whoever's action led to it — which is what {@code decidedBy} says, because
 * the record otherwise carries the user on whose thread it happened to be made.
 *
 * <p>Nothing here throws. These are called from the middle of a payment's dispatch and from the reversals job's
 * {@code finally}, where an exception would become the payment's problem: a record that cannot be built is
 * logged and left out.
 *
 * <p>No detail name here may contain a fragment AuditSanitizer masks ("wallet", "account", "pin", …): the value
 * would be stored as {@code ****}.
 */
@Slf4j
public final class RefundAudit {

	private static final String RESOURCE_TYPE = "Transaction";

	/** How much of a row's (or an upstream's) own description goes into a reason. See brief. */
	private static final int ROOM_FOR_WHAT_WAS_SAID = 300;

	private RefundAudit() {
	}

	/**
	 * The record for a reversal row written to WAIT for the reversals job: a refund queued. Null for a row in
	 * any other state, which publishes nothing — a row written off at birth (a batch entry's, while entries are
	 * not refunded one by one) is recorded by whoever decided that, with the reason only they know.
	 */
	public static AuditEvent queued(SafTransaction row) {
		return safely(() -> {
			if (row == null || row.getTransaction() == null || TranStatus.PENDING != row.getStatus()) {
				return null;
			}
			return about(row, AuditAction.TRANSACTION_REFUND_QUEUED, AuditResult.SUCCESS, null);
		});
	}

	/**
	 * The record for a refund that was to be queued and whose row could NOT be written. It is the queueing that
	 * failed — so it is filed with "queued", as a FAILURE, and not under "nothing gives this back": where the
	 * failed-transfers job is the net under the dispatch, that job queues the same refund seconds later.
	 * {@code why} says what happens next, and when the refund is owed by hand.
	 */
	public static AuditEvent couldNotBeQueued(Transaction payment, String why) {
		return safely(() -> payment == null ? null
				: about(payment, AuditAction.TRANSACTION_REFUND_QUEUED, AuditResult.FAILURE, why));
	}

	/**
	 * The record for a payment whose money is out and for which nothing will give it back by itself.
	 * {@code why} is for back office — what happened, and what to check before refunding by hand.
	 */
	public static AuditEvent notAutomatic(Transaction payment, String why) {
		return safely(() -> payment == null ? null
				: about(payment, AuditAction.TRANSACTION_REFUND_NOT_AUTOMATIC, AuditResult.FAILURE, why));
	}

	/**
	 * The record for a reversal row as the reversals job LEAVES it: made, or ended without the money being seen
	 * to go back. Null while the row still waits (deferred, or to be tried again), which publishes nothing.
	 *
	 * <p>COMPLETED is "closed", not "paid": a row is also closed on one of
	 * service-config.reversal-final-response-codes. Only the answer says which — and such an answer does not say
	 * the money is still out either ("already reversed" is one of them), so that record tells back office to
	 * check, exactly as TransactionProcessor.reportReversalClosedUnpaid tells the log.
	 */
	public static AuditEvent ended(SafTransaction row) {
		return safely(() -> {
			if (row == null || row.getTransaction() == null) {
				return null;
			}
			AuditEvent event;
			if (TranStatus.COMPLETED == row.getStatus() && ResponseCodes.TRAN_SUCCESS.equals(row.getResponseCode())) {
				event = about(row, AuditAction.TRANSACTION_REFUND_COMPLETED, AuditResult.SUCCESS, null);
			} else if (TranStatus.COMPLETED == row.getStatus()) {
				event = about(row, AuditAction.TRANSACTION_REFUND_FAILED, AuditResult.FAILURE,
						"Closed on the answer " + row.getResponseCode()
								+ (StringUtils.hasText(row.getResponseDescription())
								? " (" + brief(row.getResponseDescription()) + ")" : "")
								+ " and not tried again. This request gave no money back: check " + whose(row)
								+ " records, and refund by hand unless they show it was already returned");
			} else if (TranStatus.ABORTED == row.getStatus()) {
				event = about(row, AuditAction.TRANSACTION_REFUND_FAILED, AuditResult.FAILURE, abandoned(row));
			} else {
				return null;
			}
			event.with("answer", row.getResponseCode());
			event.with("tries", row.getAttempts());
			event.with("upstreamReference", row.getUpstreamReference());
			return event;
		});
	}

	/**
	 * Why a refund was given up on: what the job wrote on the row, and — unless the row already ends with it —
	 * what to do first. The row's words are whatever the job had to say ("Reversal aborted, max attempt limit of
	 * 25 reached", "The bank answered the refund 051 (…). It is NOT sent again"), and none of them proves the
	 * money is still out: an earlier try may have gone through with its answer lost. So this never says a refund
	 * is owed either.
	 *
	 * <p>"Already says it" is read from how the row's words END, which is always the job's own wording. The
	 * upstream's description sits inside them, in brackets, and must not be searched: a bank that answers
	 * "check digit error" has not told anyone to check its records.
	 */
	private static String abandoned(SafTransaction row) {
		var rowSays = StringUtils.hasText(row.getResponseDescription()) ? brief(row.getResponseDescription())
				: "The refund was abandoned";
		if (rowSays.endsWith("by hand")) {
			return rowSays;
		}
		return rowSays + (rowSays.endsWith(".") || rowSays.endsWith("…") ? " " : ". ") + "Check " + whose(row)
				+ " records before anything is refunded by hand";
	}

	/**
	 * The trail keeps 500 characters of a reason, and what a reason ENDS with is the part that says what to do.
	 * The words that come before it are partly an upstream's, as long as that upstream likes: they are cut here,
	 * so that the instruction never is.
	 */
	private static String brief(String text) {
		var said = text.trim();
		return said.length() <= ROOM_FOR_WHAT_WAS_SAID ? said : said.substring(0, ROOM_FOR_WHAT_WAS_SAID - 1).trim() + "…";
	}

	/** Whose records show what became of this refund: it is the wallet platform that gives a wallet debit back. */
	private static String whose(SafTransaction row) {
		return SafType.BULK_DEBIT_REVERSAL != row.getType()
				&& ExtendedType.WALLET_TO_BANK == row.getTransaction().getExtendedType()
				? "the wallet platform's" : "the bank's";
	}

	/** In words, what kind of refund a reversal row is. */
	static String kind(SafTransaction row) {
		if (SafType.BULK_DEBIT_REVERSAL == row.getType()) {
			return "batch entry refund from the bulk pool";
		}
		return ExtendedType.WALLET_TO_BANK == row.getTransaction().getExtendedType()
				? "wallet debit reversal" : "bank debit reversal";
	}

	private static AuditEvent about(SafTransaction row, AuditAction action, AuditResult result, String reason) {
		var event = about(row.getTransaction(), action, result, reason);
		event.with("refund", kind(row));
		event.with("refundRowId", row.getId());
		return event;
	}

	private static AuditEvent about(Transaction payment, AuditAction action, AuditResult result, String reason) {
		var event = AuditEvent.builder()
				.action(action)
				.result(result)
				.resourceType(RESOURCE_TYPE)
				.resourceId(payment.getId())
				.failureReason(reason)
				.build();
		// Most of these are written by a job, and there is no user on a job's thread: the record would belong
		// to nobody and appear under no client (the reason TransactionProcessor.recordBatchSettlement names the
		// client too). Where a person IS acting — an approver, an officer settling by hand — it stays theirs.
		if (WebUtil.getCurrentUser() == null) {
			event.setParticipantId(payment.getClientId());
		}
		event.with("clientId", payment.getClientId());
		event.with("reference", payment.getReference());
		event.with("amount", payment.getAmount());
		event.with("currency", payment.getCurrency());
		event.with("extendedType", payment.getExtendedType());
		event.with("batchId", payment.getBatchId());
		event.with("decidedBy", "system");
		return event;
	}

	/** A record that cannot be built is left out and logged: describing a refund must never get in its way. */
	private static AuditEvent safely(Supplier<AuditEvent> record) {
		try {
			return record.get();
		} catch (RuntimeException e) {
			log.error("A refund's audit record could not be built — the refund itself is not affected", e);
			return null;
		}
	}

}
