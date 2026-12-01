package zw.co.innbucks.online.banking.audit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditCategory;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.enums.DebitMode;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.SafType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.SafTransaction;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

// What becomes of the money a failed payment had already taken, as the audit trail records it. Every record is
// about the PAYMENT, so a payment's own trail reads through to whether its money came back.
class RefundAuditTest {

	@AfterEach
	void nobodySignedIn() {
		SecurityContextHolder.clearContext();
	}

	private static Transaction payment(ExtendedType type) {
		Transaction payment = TestFixtures.transferTransaction();       // ZWG 100, client CLIENT_ID
		payment.setExtendedType(type);
		payment.setReference("OB-REF-1");
		payment.setStatus(TranStatus.COMPLETED);
		payment.setResponseCode("006");
		return payment;
	}

	private static SafTransaction row(Transaction payment, SafType type, TranStatus status) {
		SafTransaction row = SafTransaction.builder().transaction(payment).type(type).status(status).build();
		row.setId("saf-1");
		return row;
	}

	private static SafTransaction batchRow(TranStatus status, String rowSays) {
		Transaction entry = payment(ExtendedType.INTERNAL);
		entry.setDebitMode(DebitMode.BULK);
		entry.setBatchId("batch-1");
		SafTransaction row = row(entry, SafType.BULK_DEBIT_REVERSAL, status);
		row.setResponseDescription(rowSays);
		return row;
	}

	// ---- a reversal row written to wait for the reversals job

	@Test
	void aRowThatWaitsToBeSentIsARefundQueuedAgainstThePayment() {
		Transaction payment = payment(ExtendedType.BANK_TO_WALLET);

		AuditEvent event = RefundAudit.queued(row(payment, SafType.DEBIT_REVERSAL, TranStatus.PENDING));

		assertThat(event.getAction()).isEqualTo(AuditAction.TRANSACTION_REFUND_QUEUED);
		assertThat(event.getResult()).isEqualTo(AuditResult.SUCCESS);
		assertThat(event.getResourceType()).isEqualTo("Transaction");
		assertThat(event.getResourceId()).isEqualTo(payment.getId());
		assertThat(event.getFailureReason()).isNull();
		assertThat(event.getDetails())
				.containsEntry("refund", "bank debit reversal")
				.containsEntry("refundRowId", "saf-1")
				.containsEntry("reference", "OB-REF-1")
				.containsEntry("amount", payment.getAmount())
				.containsEntry("currency", payment.getCurrency())
				.containsEntry("extendedType", ExtendedType.BANK_TO_WALLET)
				.containsEntry("clientId", payment.getClientId())
				.containsEntry("decidedBy", "system");
	}

	// The sanitizer masks any detail whose NAME contains "wallet", "account", "pin" and the like. A record that
	// reads "refund: ****" says nothing, so none of these names may contain such a fragment.
	@Test
	void noDetailIsMaskedOnItsWayIntoTheTrail() {
		Transaction payment = payment(ExtendedType.WALLET_TO_BANK);
		payment.setBatchId("batch-1");
		SafTransaction ended = row(payment, SafType.DEBIT_REVERSAL, TranStatus.COMPLETED);
		ended.setResponseCode("000");
		ended.setUpstreamReference("VG-REV-1");
		ended.setAttempts(2);

		for (AuditEvent event : List.of(RefundAudit.queued(row(payment, SafType.DEBIT_REVERSAL, TranStatus.PENDING)),
				RefundAudit.notAutomatic(payment, "why"), RefundAudit.couldNotBeQueued(payment, "why"),
				RefundAudit.ended(ended))) {
			assertThat(AuditSanitizer.sanitize(event.getDetails())).as(event.getAction().name())
					.isEqualTo(event.getDetails());
		}
	}

	@Test
	void theKindOfRefundIsSaidInWords() {
		assertThat(RefundAudit.queued(row(payment(ExtendedType.WALLET_TO_BANK), SafType.DEBIT_REVERSAL,
				TranStatus.PENDING)).getDetails()).containsEntry("refund", "wallet debit reversal");
		assertThat(RefundAudit.queued(batchRow(TranStatus.PENDING, null)).getDetails())
				.containsEntry("refund", "batch entry refund from the bulk pool")
				.containsEntry("batchId", "batch-1");
	}

	// A row written off at birth is not a refund queued, and why it was written off is known only to whoever
	// decided it: they record it. Nothing is said from here — a second, vaguer record of the same decision.
	@ParameterizedTest
	@EnumSource(value = TranStatus.class, names = {"ABORTED", "PROCESSING", "COMPLETED", "INITIATED"})
	void aRowWrittenInAnyOtherStateIsNotARefundQueued(TranStatus status) {
		assertThat(RefundAudit.queued(row(payment(ExtendedType.BANK_TO_WALLET), SafType.DEBIT_REVERSAL, status))).isNull();
		assertThat(RefundAudit.queued(batchRow(status, "Bulk debit reversals are disabled"))).isNull();
	}

	@Test
	void nothingIsSaidAboutNothing() {
		assertThat(RefundAudit.queued(null)).isNull();
		assertThat(RefundAudit.queued(SafTransaction.builder().status(TranStatus.PENDING).build())).isNull();
		assertThat(RefundAudit.ended(null)).isNull();
		assertThat(RefundAudit.ended(SafTransaction.builder().status(TranStatus.COMPLETED).build())).isNull();
		assertThat(RefundAudit.notAutomatic(null, "why")).isNull();
		assertThat(RefundAudit.couldNotBeQueued(null, "why")).isNull();
	}

	// These are called from the middle of a dispatch and from the reversals job's finally. A record that cannot
	// be built is left out; it never becomes the payment's problem.
	@Test
	void aRecordThatCannotBeBuiltIsLeftOutAndThrowsNothing() {
		Transaction unreadable = mock(Transaction.class);
		when(unreadable.getId()).thenThrow(new IllegalStateException("simulated"));
		SafTransaction ended = row(unreadable, SafType.DEBIT_REVERSAL, TranStatus.COMPLETED);
		ended.setResponseCode("000");

		assertThat(RefundAudit.queued(row(unreadable, SafType.DEBIT_REVERSAL, TranStatus.PENDING))).isNull();
		assertThat(RefundAudit.ended(ended)).isNull();
		assertThat(RefundAudit.notAutomatic(unreadable, "why")).isNull();
		assertThat(RefundAudit.couldNotBeQueued(unreadable, "why")).isNull();
	}

	// ---- a refund that was to be queued, and whose row could not be written

	// It is the QUEUEING that failed. Filed under "nothing gives this back" it would sit beside the payments an
	// officer refunds by hand — while the failed-transfers job queues the very same refund seconds later.
	@Test
	void aRefundThatCouldNotBeQueuedIsAFailedQueueingNotAPaymentNobodyRefunds() {
		Transaction payment = payment(ExtendedType.BANK_TO_WALLET);

		AuditEvent event = RefundAudit.couldNotBeQueued(payment, "The debit's reversal could not be queued");

		assertThat(event.getAction()).isEqualTo(AuditAction.TRANSACTION_REFUND_QUEUED);
		assertThat(event.getResult()).isEqualTo(AuditResult.FAILURE);
		assertThat(event.getFailureReason()).isEqualTo("The debit's reversal could not be queued");
		assertThat(event.getResourceId()).isEqualTo(payment.getId());
		assertThat(event.getDetails()).containsEntry("reference", "OB-REF-1").doesNotContainKey("refundRowId");
	}

	// ---- money that is out, and that nothing gives back by itself

	@Test
	void aPaymentNothingRefundsIsRecordedWithWhatBackOfficeShouldCheck() {
		Transaction payment = payment(ExtendedType.BANK_TO_WALLET);

		AuditEvent event = RefundAudit.notAutomatic(payment, "The wallet platform answered the credit 096. Check first");

		assertThat(event.getAction()).isEqualTo(AuditAction.TRANSACTION_REFUND_NOT_AUTOMATIC);
		assertThat(event.getResult()).isEqualTo(AuditResult.FAILURE);
		assertThat(event.getFailureReason()).isEqualTo("The wallet platform answered the credit 096. Check first");
		assertThat(event.getResourceId()).isEqualTo(payment.getId());
		assertThat(event.getDetails()).containsEntry("reference", "OB-REF-1").doesNotContainKey("refund");
	}

	// ---- a reversal row as the reversals job leaves it

	@Test
	void aRefundThatWasMadeIsRecordedWithTheUpstreamsAnswer() {
		SafTransaction made = row(payment(ExtendedType.BANK_TO_WALLET), SafType.DEBIT_REVERSAL, TranStatus.COMPLETED);
		made.setResponseCode("000");
		made.setUpstreamReference("BR-REV-1");
		made.setAttempts(1);

		AuditEvent event = RefundAudit.ended(made);

		assertThat(event.getAction()).isEqualTo(AuditAction.TRANSACTION_REFUND_COMPLETED);
		assertThat(event.getResult()).isEqualTo(AuditResult.SUCCESS);
		assertThat(event.getDetails()).containsEntry("answer", "000").containsEntry("tries", 1)
				.containsEntry("upstreamReference", "BR-REV-1").containsEntry("refund", "bank debit reversal");
	}

	// COMPLETED means closed, not paid: a row is also closed on a "final" answer. Such an answer does not say the
	// money is still out either — "already reversed" is one of them — so the record does not say a refund is
	// owed. It says what to check, as the log line for the same row does.
	@Test
	void aRefundClosedOnAFinalAnswerIsNotRecordedAsMadeNorAsOwed() {
		SafTransaction closed = row(payment(ExtendedType.BANK_TO_WALLET), SafType.DEBIT_REVERSAL, TranStatus.COMPLETED);
		closed.setResponseCode("094");
		closed.setResponseDescription("Already reversed");

		AuditEvent event = RefundAudit.ended(closed);

		assertThat(event.getAction()).isEqualTo(AuditAction.TRANSACTION_REFUND_FAILED);
		assertThat(event.getResult()).isEqualTo(AuditResult.FAILURE);
		assertThat(event.getFailureReason()).isEqualTo("Closed on the answer 094 (Already reversed) and not tried "
				+ "again. This request gave no money back: check the bank's records, and refund by hand unless "
				+ "they show it was already returned");
		assertThat(event.getFailureReason()).doesNotContain("owed");
	}

	// A wallet debit is given back by the wallet platform, so those are the records that say what became of it.
	@Test
	void aWalletRefundPointsAtTheWalletPlatformsRecords() {
		SafTransaction closed = row(payment(ExtendedType.WALLET_TO_BANK), SafType.DEBIT_REVERSAL, TranStatus.COMPLETED);
		closed.setResponseCode("025");

		assertThat(RefundAudit.ended(closed).getFailureReason()).isEqualTo("Closed on the answer 025 and not tried "
				+ "again. This request gave no money back: check the wallet platform's records, and refund by hand "
				+ "unless they show it was already returned");
	}

	@Test
	void aRefundThatWasAbandonedIsRecordedWithWhy() {
		SafTransaction abandoned = row(payment(ExtendedType.WALLET_TO_BANK), SafType.DEBIT_REVERSAL, TranStatus.ABORTED);
		abandoned.setResponseDescription("Reversal aborted, max attempt limit of 25 reached");
		abandoned.setAttempts(25);

		AuditEvent event = RefundAudit.ended(abandoned);

		assertThat(event.getAction()).isEqualTo(AuditAction.TRANSACTION_REFUND_FAILED);
		// what the job wrote, then what to do first — and never that a refund is owed: a try whose answer was
		// lost may have gone through
		assertThat(event.getFailureReason()).isEqualTo("Reversal aborted, max attempt limit of 25 reached. Check "
				+ "the wallet platform's records before anything is refunded by hand");
		assertThat(event.getDetails()).containsEntry("tries", 25).containsEntry("refund", "wallet debit reversal");
	}

	@Test
	void aRefundTheRowAlreadySaysToCheckIsNotToldTwice() {
		SafTransaction unanswered = batchRow(TranStatus.ABORTED, "The refund was sent to the bank and not answered. "
				+ "It is NOT sent again: check the bank's records before refunding by hand");

		assertThat(RefundAudit.ended(unanswered).getFailureReason()).isEqualTo(unanswered.getResponseDescription());
	}

	// a batch entry's share is in the BANK's pool, whatever the entry itself was paying
	@Test
	void aBatchEntrysRefundTheBankRefusesSaysWhereToLook() {
		assertThat(RefundAudit.ended(batchRow(TranStatus.ABORTED, "The bank answered the refund 051. It is NOT sent again"))
				.getFailureReason()).isEqualTo("The bank answered the refund 051. It is NOT sent again. Check the "
				+ "bank's records before anything is refunded by hand");
	}

	// The bank's own description is part of what the job writes on the row. Whether the row "already says to
	// check" is read from how the row's words END — the job's own wording — and never by searching them: a bank
	// that answers "check digit error" has not told anyone to check its records.
	@Test
	void theBanksOwnWordsCannotSwitchTheInstructionOff() {
		assertThat(RefundAudit.ended(batchRow(TranStatus.ABORTED,
				"The bank answered the refund 030 (Check digit error, please check the account). It is NOT sent again"))
				.getFailureReason()).endsWith("It is NOT sent again. Check the bank's records before anything is "
				+ "refunded by hand");
	}

	@Test
	void aRowThatEndsItsOwnSentenceIsNotGivenASecondFullStop() {
		assertThat(RefundAudit.ended(batchRow(TranStatus.ABORTED, "Bulk debit reversals are disabled. "))
				.getFailureReason()).isEqualTo("Bulk debit reversals are disabled. Check the bank's records before "
				+ "anything is refunded by hand");
	}

	@Test
	void aRefundAbandonedWithNothingOnItsRowStillSaysWhatToDo() {
		assertThat(RefundAudit.ended(row(payment(ExtendedType.BANK_TO_WALLET), SafType.DEBIT_REVERSAL,
				TranStatus.ABORTED)).getFailureReason()).isEqualTo("The refund was abandoned. Check the bank's "
				+ "records before anything is refunded by hand");
	}

	// The trail keeps 500 characters of a reason, and what a reason ENDS with is the part that says what to do.
	// What comes before it is partly an upstream's own description, as long as that upstream likes — so THAT is
	// what is cut, never the instruction.
	@Test
	void anUpstreamThatSaysAGreatDealNeverPushesTheInstructionOffTheEnd() {
		String aGreatDeal = "The original transaction could not be located. ".repeat(40);        // ~1,900 characters
		SafTransaction closed = row(payment(ExtendedType.WALLET_TO_BANK), SafType.DEBIT_REVERSAL, TranStatus.COMPLETED);
		closed.setResponseCode("025");
		closed.setResponseDescription(aGreatDeal);
		SafTransaction refused = batchRow(TranStatus.ABORTED, "The bank answered the refund 051 (" + aGreatDeal
				+ "). It is NOT sent again");

		String closedReason = RefundAudit.ended(closed).getFailureReason();
		String refusedReason = RefundAudit.ended(refused).getFailureReason();

		assertThat(closedReason.length()).isLessThanOrEqualTo(500);
		assertThat(closedReason).startsWith("Closed on the answer 025 (The original transaction could not be located.")
				.endsWith("check the wallet platform's records, and refund by hand unless they show it was already returned");
		assertThat(refusedReason.length()).isLessThanOrEqualTo(500);
		assertThat(refusedReason).startsWith("The bank answered the refund 051 (")
				.endsWith("… Check the bank's records before anything is refunded by hand");
	}

	@Test
	void theJobsOwnLongestSentenceIsKeptWhole() {
		SafTransaction outcomeUnknown = batchRow(TranStatus.ABORTED, "The refund may have been sent to the bank, and "
				+ "what became of it was not recorded. It is NOT sent again: check the bank's records before refunding by hand");

		assertThat(RefundAudit.ended(outcomeUnknown).getFailureReason())
				.isEqualTo(outcomeUnknown.getResponseDescription());
	}

	// A row handed back to wait — deferred, or to be tried again — has not ended.
	@Test
	void aRefundThatStillWaitsSaysNothing() {
		assertThat(RefundAudit.ended(row(payment(ExtendedType.BANK_TO_WALLET), SafType.DEBIT_REVERSAL,
				TranStatus.PENDING))).isNull();
		assertThat(RefundAudit.ended(row(payment(ExtendedType.BANK_TO_WALLET), SafType.DEBIT_REVERSAL,
				TranStatus.PROCESSING))).isNull();
	}

	// ---- whose record it is

	// Most of these are written by a job, with nobody on the thread: left alone the record would belong to nobody
	// and appear under no client. So it is given to the payment's client.
	@Test
	void writtenByAJobTheRecordBelongsToThePaymentsClient() {
		Transaction payment = payment(ExtendedType.BANK_TO_WALLET);

		assertThat(RefundAudit.notAutomatic(payment, "why").getParticipantId()).isEqualTo(payment.getClientId());
	}

	// Where a person is acting — an approver, an officer settling by hand — the record stays theirs, and the
	// publisher fills them in. The client is still named, in the details.
	@Test
	void whereAPersonIsActingTheRecordIsLeftToThem() {
		var user = TestFixtures.authenticatedUser();
		SecurityContextHolder.getContext().setAuthentication(
				new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));
		Transaction payment = payment(ExtendedType.BANK_TO_WALLET);

		AuditEvent event = RefundAudit.notAutomatic(payment, "why");

		assertThat(event.getParticipantId()).isNull();
		assertThat(event.getDetails()).containsEntry("clientId", payment.getClientId());
	}

	// The four records are found with the payment's own: same category.
	@Test
	void theRecordsSitWithThePaymentsOwn() {
		for (AuditAction action : List.of(AuditAction.TRANSACTION_REFUND_QUEUED,
				AuditAction.TRANSACTION_REFUND_NOT_AUTOMATIC, AuditAction.TRANSACTION_REFUND_COMPLETED,
				AuditAction.TRANSACTION_REFUND_FAILED)) {
			assertThat(action.getCategory()).isEqualTo(AuditCategory.TRANSACTION);
		}
	}
}
