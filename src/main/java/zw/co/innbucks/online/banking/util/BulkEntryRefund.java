package zw.co.innbucks.online.banking.util;

import org.springframework.util.StringUtils;
import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.core.dto.enums.Channel;
import zw.co.innbucks.core.dto.enums.ExtendedTypeDto;
import zw.co.innbucks.core.dto.enums.MessageType;
import zw.co.innbucks.core.dto.enums.PaymentTypeDto;
import zw.co.innbucks.core.dto.enums.TransactionTypeDto;
import zw.co.innbucks.core.util.TransactionUtil;
import zw.co.innbucks.online.banking.domain.enums.BatchType;
import zw.co.innbucks.online.banking.domain.enums.DebitMode;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.SafType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.model.Batch;
import zw.co.innbucks.online.banking.domain.model.SafTransaction;
import zw.co.innbucks.online.banking.domain.model.Transaction;

import java.util.HashMap;

/**
 * Handing back the money of ONE entry of a batch that was paid for and then not paid out.
 *
 * <p>A batch debited in one go (DebitMode.BULK) puts its whole total into the bank's bulk disbursement pool,
 * and each entry is then paid out of that pool. An entry that fails after the debit leaves its share there.
 * Reversing the debit is not the way back: it is ONE movement for the whole basket, and unwinding it returns
 * the entries that WERE paid as well — which is why bulk debit reversals were switched off, and why
 * TransactionProcessor.processPendingBulkDebitReversals stays unscheduled.
 *
 * <p>The way back used here is the bank's own per-entry operation: a payout from that pool, of that entry's
 * amount, under the basket's reference — whose destination is the account the basket was debited from
 * ({@link #payout}). It is not a reversal of anything, and it can never move more than the amount it names.
 *
 * <p>Two things follow from its being an ordinary payout:
 * <ul>
 *   <li>Payouts of a basket share its reference, so the bank cannot tell a repeat from a new one. The refund
 *       is therefore sent ONCE (TransactionProcessor.refundBulkEntry): anything short of a clear "done" ends it
 *       for back office, and only a request that provably never left is tried again.</li>
 *   <li>It only applies where the basket's money IS in that pool: a basket debited from a BANK account with
 *       entries that are internal transfers or bank-to-wallet credits ({@link #fundedFromTheBanksPool}). An RTGS
 *       or ZIPIT basket is held in another suspense and paid out another way; its entries stay back office's.</li>
 * </ul>
 *
 * <p>Ships OFF (service-config.bulk-entry-refund-enabled): bankers-realm must accept a BULK_DISBURSEMENT to
 * the paying account, and should refuse to pay out of a basket more than its debit put in.
 */
public final class BulkEntryRefund {

	private BulkEntryRefund() {
	}

	/**
	 * Is this an entry of a basket that a BANK account paid for in one debit into the bank's bulk disbursement
	 * pool? Only such an entry's money can be handed back by a payout from that pool.
	 */
	public static boolean fundedFromTheBanksPool(Transaction entry) {
		return entry != null
				&& TranType.TRANSFER == entry.getType()
				&& DebitMode.BULK == entry.getDebitMode()
				&& StringUtils.hasText(entry.getBatchId())
				&& StringUtils.hasText(entry.getDebitReference())
				&& (ExtendedType.INTERNAL == entry.getExtendedType()
						|| ExtendedType.BANK_TO_WALLET == entry.getExtendedType())
				&& !TransactionUtil.isWalletAccount(entry.getSourceAccount());
	}

	/**
	 * Is the entry on record as finished and NOT paid? COMPLETED means finished, not paid: the code says which.
	 * An entry still PROCESSING (held, or in flight) or one that ERRORed is not this — what became of it is not
	 * known from its record, and money is never handed back on a guess.
	 */
	public static boolean finishedUnpaid(Transaction entry) {
		return entry != null
				&& TranStatus.COMPLETED == entry.getStatus()
				&& StringUtils.hasText(entry.getResponseCode())
				&& !ResponseCodes.TRAN_SUCCESS.equals(entry.getResponseCode());
	}

	/** The queue row for an entry's refund, waiting for TransactionProcessor.processPendingReversals. */
	public static SafTransaction pending(Transaction entry) {
		return SafTransaction.builder().transaction(entry).type(SafType.BULK_DEBIT_REVERSAL)
				.status(TranStatus.PENDING).build();
	}

	/**
	 * Why this entry's money cannot be handed back out of this batch's pool — or null when it can. Every check
	 * here refuses rather than guesses: a refund is real money leaving the pool, and a wrong one is taken from
	 * the entries of other batches.
	 */
	public static String refusal(Transaction entry, Batch batch) {
		if (!fundedFromTheBanksPool(entry)) {
			return "it is not an entry of a batch paid from a bank account's single debit";
		}
		if (batch == null) {
			return "its batch could not be found";
		}
		if (BatchType.INTERNAL_TRANSFER != batch.getType() || DebitMode.BULK != batch.getDebitMode()) {
			return "its batch is not paid out of the bulk disbursement pool";
		}
		if (batch.isMultiSourceAccount()) {
			return "its batch has more than one paying account";
		}
		if (!StringUtils.hasText(batch.getSourceAccount()) || TransactionUtil.isWalletAccount(batch.getSourceAccount())) {
			return "its batch was not debited from a bank account";
		}
		if (!entry.getDebitReference().equals(batch.getDebitReference())) {
			return "it does not carry its batch's debit reference";
		}
		if (entry.getAmount() == null || entry.getAmount().signum() <= 0 || entry.getCurrency() == null
				|| entry.getCurrency() != batch.getCurrency()) {
			return "its amount or currency is not the batch's";
		}
		if (!finishedUnpaid(entry)) {
			return "it is not on record as finished and unpaid";
		}
		if (entry.isDebitReversed()) {
			return "its money has already been handed back";
		}
		return null;
	}

	/**
	 * The refund as the bank is asked for it: one more payout of this basket — TRANSFER + BULK_DISBURSEMENT, the
	 * basket's reference, the paying account named as the source exactly as every payout names it — of this
	 * entry's amount, to the paying account itself.
	 */
	public static TransactionDto payout(Transaction entry, Batch batch) {
		return TransactionDto.builder()
				.currency(batch.getCurrency())
				.amount(TransactionUtil.getAmountInMinorCurrency(entry.getAmount()))
				.sourceAccount(batch.getSourceAccount())
				.sourceAccountBranch(batch.getSourceAccountBranch())
				.destinationAccount(batch.getSourceAccount())
				.destinationAccountBranch(batch.getSourceAccountBranch())
				.channel(Channel.WEB)
				.messageType(MessageType.REQUEST)
				.paymentType(PaymentTypeDto.ACCOUNT)
				.reference(batch.getDebitReference())
				.narration(String.format("Refund of unpaid batch entry - %s", batch.getReference()))
				.transactionType(TransactionTypeDto.TRANSFER)
				.extendedType(ExtendedTypeDto.BULK_DISBURSEMENT)
				.additionalData(new HashMap<>())
				.build();
	}
}
