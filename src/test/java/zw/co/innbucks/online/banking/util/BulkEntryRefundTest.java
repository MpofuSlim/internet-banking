package zw.co.innbucks.online.banking.util;

import org.junit.jupiter.api.Test;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.dto.enums.ExtendedTypeDto;
import zw.co.innbucks.core.dto.enums.MessageType;
import zw.co.innbucks.core.dto.enums.TransactionTypeDto;
import zw.co.innbucks.core.util.TransactionUtil;
import zw.co.innbucks.online.banking.domain.enums.BatchType;
import zw.co.innbucks.online.banking.domain.enums.DebitMode;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.SafType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.model.Batch;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.math.BigDecimal;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * One batch entry's money handed back out of the bank's bulk disbursement pool. The refund is real money
 * leaving a pool that other batches' entries are also paid from, so these tests are mostly about when it must
 * NOT be made, and about the request never being anything but a payout of that one entry's amount.
 */
class BulkEntryRefundTest {

	private static Batch basket() {
		Batch batch = TestFixtures.batch();          // BULK, ZWG, debited from bank account 1000000001
		batch.setId("batch-1");
		batch.setType(BatchType.INTERNAL_TRANSFER);
		batch.setDebitReference("BULK-DEBIT-REF");
		batch.setSourceAccountBranch("001");
		return batch;
	}

	/** An entry of that basket that finished and was not paid: the bank refused its payout. */
	private static Transaction unpaidEntry() {
		Transaction entry = TestFixtures.transferTransaction();   // INTERNAL, ZWG 100, from 1000000001
		entry.setDebitMode(DebitMode.BULK);
		entry.setBatchId("batch-1");
		entry.setDebitReference("BULK-DEBIT-REF");
		entry.setStatus(TranStatus.COMPLETED);
		entry.setResponseCode("051");
		return entry;
	}

	private static Transaction unpaidEntry(Consumer<Transaction> change) {
		Transaction entry = unpaidEntry();
		change.accept(entry);
		return entry;
	}

	private static Batch basket(Consumer<Batch> change) {
		Batch batch = basket();
		change.accept(batch);
		return batch;
	}

	// ---- whose money is in the bank's pool ----

	@Test
	void anInternalOrBankToWalletEntryOfABatchABankAccountPaidForIsFundedFromThePool() {
		assertThat(BulkEntryRefund.fundedFromTheBanksPool(unpaidEntry())).isTrue();
		assertThat(BulkEntryRefund.fundedFromTheBanksPool(
				unpaidEntry(entry -> entry.setExtendedType(ExtendedType.BANK_TO_WALLET)))).isTrue();
	}

	// An RTGS or ZIPIT basket is held in another suspense and paid out another way; a payout from the bulk
	// disbursement pool would take that money from other batches.
	@Test
	void anEntryOfAnyOtherKindOfBatchIsNot() {
		assertThat(BulkEntryRefund.fundedFromTheBanksPool(
				unpaidEntry(entry -> entry.setExtendedType(ExtendedType.RTGS)))).isFalse();
		assertThat(BulkEntryRefund.fundedFromTheBanksPool(
				unpaidEntry(entry -> entry.setExtendedType(ExtendedType.ZIPIT)))).isFalse();
		assertThat(BulkEntryRefund.fundedFromTheBanksPool(
				unpaidEntry(entry -> entry.setExtendedType(ExtendedType.WALLET_TO_BANK)))).isFalse();
		assertThat(BulkEntryRefund.fundedFromTheBanksPool(
				unpaidEntry(entry -> entry.setType(TranType.UTILITY)))).isFalse();
	}

	@Test
	void nothingThatWasNotPaidForByABatchesSingleBankDebitIs() {
		assertThat(BulkEntryRefund.fundedFromTheBanksPool(null)).isFalse();
		// debited on its own: its own debit is its own to reverse
		assertThat(BulkEntryRefund.fundedFromTheBanksPool(
				unpaidEntry(entry -> entry.setDebitMode(DebitMode.INDIVIDUAL)))).isFalse();
		assertThat(BulkEntryRefund.fundedFromTheBanksPool(unpaidEntry(entry -> entry.setBatchId(" ")))).isFalse();
		// never reached the debit
		assertThat(BulkEntryRefund.fundedFromTheBanksPool(unpaidEntry(entry -> entry.setDebitReference(null)))).isFalse();
		// paid from a wallet: whatever was debited, it was not the bank's pool that received it
		assertThat(BulkEntryRefund.fundedFromTheBanksPool(
				unpaidEntry(entry -> entry.setSourceAccount("2001000002")))).isFalse();
	}

	// ---- what "not paid" means on the record ----

	// COMPLETED means finished, not paid; the code says which. PROCESSING and ERROR say nothing certain about
	// whether money moved, and money is never handed back on a guess.
	@Test
	void onlyAnEntryThatFinishedWithSomethingOtherThanSuccessIsOnRecordAsUnpaid() {
		assertThat(BulkEntryRefund.finishedUnpaid(unpaidEntry())).isTrue();

		assertThat(BulkEntryRefund.finishedUnpaid(null)).isFalse();
		assertThat(BulkEntryRefund.finishedUnpaid(unpaidEntry(entry -> entry.setResponseCode("000")))).isFalse();
		assertThat(BulkEntryRefund.finishedUnpaid(unpaidEntry(entry -> entry.setResponseCode(null)))).isFalse();
		assertThat(BulkEntryRefund.finishedUnpaid(unpaidEntry(entry -> entry.setStatus(TranStatus.PROCESSING)))).isFalse();
		assertThat(BulkEntryRefund.finishedUnpaid(unpaidEntry(entry -> entry.setStatus(TranStatus.ERROR)))).isFalse();
	}

	// ---- the guards ----

	@Test
	void anUnpaidEntryOfItsOwnBatchCanBeRefunded() {
		assertThat(BulkEntryRefund.refusal(unpaidEntry(), basket())).isNull();
	}

	@Test
	void everythingElseIsRefusedRatherThanGuessedAt() {
		assertThat(BulkEntryRefund.refusal(unpaidEntry(entry -> entry.setExtendedType(ExtendedType.RTGS)), basket()))
				.contains("not an entry of a batch paid from a bank account's single debit");
		assertThat(BulkEntryRefund.refusal(unpaidEntry(), null)).contains("batch could not be found");
		assertThat(BulkEntryRefund.refusal(unpaidEntry(), basket(batch -> batch.setType(BatchType.RTGS_TRANSFER))))
				.contains("not paid out of the bulk disbursement pool");
		assertThat(BulkEntryRefund.refusal(unpaidEntry(), basket(batch -> batch.setDebitMode(DebitMode.INDIVIDUAL))))
				.contains("not paid out of the bulk disbursement pool");
		assertThat(BulkEntryRefund.refusal(unpaidEntry(), basket(batch -> batch.setMultiSourceAccount(true))))
				.contains("more than one paying account");
		assertThat(BulkEntryRefund.refusal(unpaidEntry(), basket(batch -> batch.setSourceAccount("2001000002"))))
				.contains("not debited from a bank account");
		assertThat(BulkEntryRefund.refusal(unpaidEntry(), basket(batch -> batch.setSourceAccount(null))))
				.contains("not debited from a bank account");
		// another batch's debit: paying it out of THIS batch's share would be someone else's money
		assertThat(BulkEntryRefund.refusal(unpaidEntry(), basket(batch -> batch.setDebitReference("ANOTHER-DEBIT"))))
				.contains("does not carry its batch's debit reference");
		assertThat(BulkEntryRefund.refusal(unpaidEntry(), basket(batch -> batch.setDebitReference(null))))
				.contains("does not carry its batch's debit reference");
		assertThat(BulkEntryRefund.refusal(unpaidEntry(entry -> entry.setAmount(BigDecimal.ZERO)), basket()))
				.contains("amount or currency");
		assertThat(BulkEntryRefund.refusal(unpaidEntry(entry -> entry.setAmount(null)), basket()))
				.contains("amount or currency");
		assertThat(BulkEntryRefund.refusal(unpaidEntry(entry -> entry.setCurrency(Currency.USD)), basket()))
				.contains("amount or currency");
	}

	// The two that matter most: an entry that WAS paid, and one already refunded. Either would pay twice.
	@Test
	void anEntryThatWasPaidOrAlreadyRefundedIsNeverRefunded() {
		assertThat(BulkEntryRefund.refusal(unpaidEntry(entry -> entry.setResponseCode("000")), basket()))
				.contains("not on record as finished and unpaid");
		assertThat(BulkEntryRefund.refusal(unpaidEntry(entry -> entry.setStatus(TranStatus.PROCESSING)), basket()))
				.contains("not on record as finished and unpaid");
		assertThat(BulkEntryRefund.refusal(unpaidEntry(entry -> entry.setDebitReversed(true)), basket()))
				.contains("already been handed back");
	}

	// ---- the request ----

	// A payout like every other of this basket — its reference, the paying account named as the source — of
	// this entry's amount and nothing else, back to the paying account. NOT a reversal, and NOT the bulk
	// credit that unwinds the whole basket.
	@Test
	void theRefundIsAPayoutOfThatOneEntrysAmountBackToTheAccountTheBatchWasDebitedFrom() {
		Transaction entry = unpaidEntry(e -> e.setAmount(new BigDecimal("12.34")));

		var request = BulkEntryRefund.payout(entry, basket());

		assertThat(request.getMessageType()).isEqualTo(MessageType.REQUEST);
		assertThat(request.getTransactionType()).isEqualTo(TransactionTypeDto.TRANSFER);
		assertThat(request.getExtendedType()).isEqualTo(ExtendedTypeDto.BULK_DISBURSEMENT);
		assertThat(request.getReference()).isEqualTo("BULK-DEBIT-REF");
		assertThat(request.getAmount()).isEqualTo(TransactionUtil.getAmountInMinorCurrency(new BigDecimal("12.34")));
		assertThat(request.getCurrency()).isEqualTo(Currency.ZWG);
		assertThat(request.getSourceAccount()).isEqualTo("1000000001");
		assertThat(request.getDestinationAccount()).isEqualTo("1000000001");
		assertThat(request.getSourceAccountBranch()).isEqualTo("001");
		assertThat(request.getDestinationAccountBranch()).isEqualTo("001");
		assertThat(request.getNarration()).isEqualTo("Refund of unpaid batch entry - BATCH-REF");
		assertThat(request.getOriginalReference()).isNull();
	}

	// The account the BATCH was debited from, whatever the entry itself names.
	@Test
	void theRefundGoesToTheBatchesAccountNotTheEntrys() {
		var request = BulkEntryRefund.payout(unpaidEntry(entry -> entry.setSourceAccount("1000000777")), basket());

		assertThat(request.getDestinationAccount()).isEqualTo("1000000001");
		assertThat(request.getSourceAccount()).isEqualTo("1000000001");
	}

	// ---- the queue row ----

	@Test
	void theQueueRowWaitsForTheReversalsJob() {
		Transaction entry = unpaidEntry();

		var row = BulkEntryRefund.pending(entry);

		assertThat(row.getType()).isEqualTo(SafType.BULK_DEBIT_REVERSAL);
		assertThat(row.getStatus()).isEqualTo(TranStatus.PENDING);
		assertThat(row.getTransaction()).isSameAs(entry);
	}

	// Where the reversal row of a failed transfer is written by code that predates this (the failed-transfers
	// job, a held credit declined): a batch entry's row waits only when entries may be refunded AND its money is
	// in the pool. Every other bulk line's is written ABORTED, as it always was.
	@Test
	void aBulkLinesReversalRowWaitsOnlyWhenItsMoneyCanBeHandedBack() {
		var entry = unpaidEntry(e -> e.setExtendedType(ExtendedType.BANK_TO_WALLET));

		var waiting = ServiceUtils.debitReversal(entry, true);
		assertThat(waiting.getType()).isEqualTo(SafType.BULK_DEBIT_REVERSAL);
		assertThat(waiting.getStatus()).isEqualTo(TranStatus.PENDING);
		assertThat(waiting.getResponseDescription()).isNull();

		for (var aborted : new zw.co.innbucks.online.banking.domain.model.SafTransaction[]{
				ServiceUtils.debitReversal(entry, false),
				ServiceUtils.debitReversal(entry),
				ServiceUtils.debitReversal(unpaidEntry(e -> e.setExtendedType(ExtendedType.RTGS)), true)}) {
			assertThat(aborted.getType()).isEqualTo(SafType.BULK_DEBIT_REVERSAL);
			assertThat(aborted.getStatus()).isEqualTo(TranStatus.ABORTED);
			assertThat(aborted.getResponseDescription()).isEqualTo("Bulk debit reversals are disabled");
		}

		// a line debited on its own is untouched by any of this
		var individual = ServiceUtils.debitReversal(unpaidEntry(e -> e.setDebitMode(DebitMode.INDIVIDUAL)), true);
		assertThat(individual.getType()).isEqualTo(SafType.DEBIT_REVERSAL);
		assertThat(individual.getStatus()).isEqualTo(TranStatus.PENDING);
	}
}
