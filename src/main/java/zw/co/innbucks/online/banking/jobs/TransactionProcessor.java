package zw.co.innbucks.online.banking.jobs;

import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.cp.lock.FencedLock;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.annotation.Schedules;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.core.dto.enums.ExtendedTypeDto;
import zw.co.innbucks.core.dto.enums.MessageType;
import zw.co.innbucks.core.dto.enums.PaymentTypeDto;
import zw.co.innbucks.core.dto.enums.TransactionTypeDto;
import zw.co.innbucks.core.dto.profile.BankDto;
import zw.co.innbucks.core.model.BankTranType;
import zw.co.innbucks.core.rest.client.BankersRealmClient;
import zw.co.innbucks.core.rest.client.TrustlinkClient;
import zw.co.innbucks.core.rest.client.VeenguClient;
import zw.co.innbucks.core.util.TransactionUtil;
import zw.co.innbucks.core.util.Util;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.enums.BatchEntryValidationMode;
import zw.co.innbucks.online.banking.domain.enums.RecipientList;
import zw.co.innbucks.online.banking.domain.enums.BatchType;
import zw.co.innbucks.online.banking.domain.enums.DebitMode;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.NotificationReviewReasonCode;
import zw.co.innbucks.online.banking.domain.enums.NotificationStatus;
import zw.co.innbucks.online.banking.domain.enums.SafType;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.audit.RefundAudit;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.model.Batch;
import zw.co.innbucks.online.banking.domain.model.SafTransaction;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.service.AuthProfileService;
import zw.co.innbucks.online.banking.service.BackOfficeRtgsService;
import zw.co.innbucks.online.banking.service.BackOfficeStpHolidayService;
import zw.co.innbucks.online.banking.service.BatchService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.SafTransactionService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.util.ResponseCodes;
import zw.co.innbucks.online.banking.util.BulkEntryRefund;
import zw.co.innbucks.online.banking.util.SingleLegOutcome;
import zw.co.innbucks.online.banking.util.WalletLegOutcome;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import static zw.co.innbucks.core.util.AdditionalDataTags.IMTT_WAIVED;
import static zw.co.innbucks.core.util.AdditionalDataTags.IMTT_WAIVER_REASON;
import static zw.co.innbucks.core.util.AdditionalDataTags.RECEIVER_BANK_NAME;
import static zw.co.innbucks.core.util.AdditionalDataTags.RECEIVER_BANK_SWIFT_CODE;
import static zw.co.innbucks.core.util.AdditionalDataTags.RECEIVER_FULL_NAME;
import static zw.co.innbucks.core.util.AdditionalDataTags.SENDER_FULL_NAME;
import static zw.co.innbucks.online.banking.domain.enums.ExtendedType.BANK_TO_WALLET;
import static zw.co.innbucks.online.banking.domain.enums.ExtendedType.INTERNAL;
import static zw.co.innbucks.online.banking.domain.enums.ExtendedType.RTGS;
import static zw.co.innbucks.online.banking.domain.enums.ExtendedType.WALLET_TO_BANK;
import static zw.co.innbucks.online.banking.domain.enums.ExtendedType.ZIPIT;
import static zw.co.innbucks.online.banking.domain.enums.ParticipantType.BACK_OFFICE;
import static zw.co.innbucks.online.banking.domain.enums.TranStatus.AUTH_APPROVED;
import static zw.co.innbucks.online.banking.domain.enums.TranStatus.BULK_DEBIT_APPROVED;
import static zw.co.innbucks.online.banking.domain.enums.TranStatus.PENDING_VERIFICATION;
import static zw.co.innbucks.online.banking.util.ServiceUtils.debitReversal;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getReference;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getRtgsReviewNotificationEmailBody;
import static zw.co.innbucks.online.banking.util.ServiceUtils.mapSafResponse;

@Slf4j
@Service
@RequiredArgsConstructor
public class TransactionProcessor {

	protected final BatchService          batchService;
	protected final ServiceConfig         serviceConfig;
	protected final TrustlinkClient       trustlinkClient;
	protected final TransactionService    transactionService;
	protected final AuthProfileService    authProfileService;
	protected final BankersRealmClient    bankersRealmClient;
	protected final SafTransactionService safTransactionService;
	protected final ParticipantService    participantService;
	protected final BackOfficeRtgsService backOfficeRtgsService;
	protected final NotificationService   notificationService;
	protected final HazelcastInstance     hazelcastInstance;
	protected final AuditEventPublisher   auditEventPublisher;

	protected final BackOfficeStpHolidayService holidayService;
	protected final SystemSettingService systemSettingService;
	protected final VeenguClient          walletClient;

	/** Every audit record about a batch names it the same way (see BatchServiceImpl). */
	private static final String AUDIT_RESOURCE_TYPE = "Batch";

	/**
	 * The dispatch run's cluster lock. Whoever holds it is the one posting to the bank's bulk disbursement pool:
	 * a dispatch run paying entries out of it, or a batch entry's refund (refundBulkEntry) paying one back.
	 */
	static final String DISPATCH_LOCK = "pending-batch-transactions-poller";

	/** What a batch entry's refund row says from the moment its request may have gone until its outcome is written. */
	static final String BULK_ENTRY_REFUND_OUTCOME_NOT_RECORDED = "The refund may have been sent to the bank, and what "
			+ "became of it was not recorded. It is NOT sent again: check the bank's records before refunding by hand";

	/** What a reversal row says when it is ended because its payment reads paid. */
	static final String REVERSAL_OF_A_PAID_PAYMENT = "Not reversed: the payment reads paid";

	/** How long a reversal row counts as just written, while its payment's own outcome may still be on its way to disk. */
	static final Duration REVERSAL_ROW_IS_FRESH_FOR = Duration.ofMinutes(2);

	/** What the failed-transfers job writes on the row of a batch entry whose refund should have been queued and was not. */
	static final String BULK_ENTRY_REFUND_NOT_QUEUED = "The entry's refund was not queued when the wallet declined its "
			+ "credit. Refund it by hand";

	private ExecutorService batchExecutor;

	/**
	 * How a batch ENDED. The trail already records the upload and every approval, but until now it went
	 * quiet at the moment the money actually moved — the outcome, which is the part an investigator is
	 * usually looking for, existed only in the log file.
	 *
	 * Only terminal states are recorded: the reporter also parks a batch back in INITIATED for its next
	 * pass, and a record per pass would bury the settlements in noise. There is no user on these threads
	 * — the poller did this, not a person — so the client is set explicitly, or the record would belong
	 * to nobody and appear under no client.
	 */
	private void recordBatchSettlement(Batch batch) {

		AuditAction action = switch (batch.getStatus()) {
			case COMPLETED -> AuditAction.BATCH_PROCESSED;
			case BULK_DEBIT_FAILED, ERROR -> AuditAction.BATCH_FAILED;
			default -> null;   // still in flight — nothing to say yet
		};

		if (action == null) {
			return;
		}

		var event = AuditEvent.builder()
				.action(action)
				.result(AuditAction.BATCH_PROCESSED == action ? AuditResult.SUCCESS : AuditResult.FAILURE)
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(batch.getId())
				.participantId(batch.getClientId())
				.failureReason(AuditAction.BATCH_FAILED == action ? batch.getResponseDescription() : null)
				.build();

		event.with("reference", batch.getReference());
		event.with("status", batch.getStatus());
		event.with("currency", batch.getCurrency());
		event.with("responseCode", batch.getResponseCode());
		event.with("responseDescription", batch.getResponseDescription());

		auditEventPublisher.publish(event);
	}

	@PostConstruct
	void initExecutor() {
		var counter = new java.util.concurrent.atomic.AtomicInteger();
		batchExecutor = Executors.newFixedThreadPool(serviceConfig.getBatchProcessorThreads(),
				r -> {
					var t = new Thread(r, "batch-processor-" + counter.incrementAndGet());
					t.setDaemon(true);
					return t;
				});
	}

	/**
	 * A failed wallet credit only has its bank debit given back when the wallet's answer is listed in
	 * service-config.reverse-debit-only-response-codes — an unlisted answer is left alone on purpose,
	 * because after an ambiguous one the credit may still have happened. So an environment that lists
	 * nothing strands the debit of EVERY bank-to-wallet transfer whose credit fails, quietly, one
	 * transfer at a time. Say so once, where whoever is bringing the environment up will see it.
	 */
	@PostConstruct
	void warnWhenNoDebitWillBeGivenBack() {
		if (CollectionUtils.isEmpty(serviceConfig.getReverseDebitOnlyResponseCodes())) {
			log.error("service-config.reverse-debit-only-response-codes is empty: a bank-to-wallet transfer whose "
					+ "wallet credit is REFUSED will NOT have its bank debit given back automatically. List the wallet "
					+ "response codes that mean the credit definitely failed. (A credit that could not be SENT is a "
					+ "separate matter: service-config.unsent-second-leg-give-back-enabled.)");
		}
	}

	@PreDestroy
	void shutdownExecutor() {
		batchExecutor.shutdown();
	}

	@Scheduled(fixedDelayString = "${app.job.schedule.pending-batch-transactions:3000}",
			initialDelayString = "4500")
	public void processPendingBatchTransactions() {

		// The same-account serialization below only holds cluster-wide if ONE node dispatches per
		// cycle: the per-row claim stops a double debit of the same row, but two nodes claiming
		// DIFFERENT rows of the same account would still debit it concurrently — the very contention
		// this poller now exists to avoid. Same pattern as the ZIPIT and SWIFT pollers; a node that
		// misses the lock skips and retries next cycle, which costs nothing (the winner is already
		// draining the queue, and the claims still guard any overlap).
		FencedLock lock = hazelcastInstance.getCPSubsystem().getLock(DISPATCH_LOCK);
		if (!lock.tryLock()) {
			log.debug("Pending batch transactions poller is running on another instance — skipping this cycle");
			return;
		}
		try {
			processPendingBatchTransactionsLocked();
		} finally {
			lock.unlock();
		}
	}

	private void processPendingBatchTransactionsLocked() {

		//get batch transactions still pending processing
		var transactions = transactionService.getPendingBatchTransactions(serviceConfig.getTranPollerLimit(),
				Arrays.asList(AUTH_APPROVED, BULK_DEBIT_APPROVED),
				Arrays.asList(INTERNAL, BANK_TO_WALLET, WALLET_TO_BANK, RTGS, ZIPIT));

		if (!CollectionUtils.isEmpty(transactions)) {
			log.info("Processing {} pending batch transaction(s)", transactions.size());
		} else {
			log.debug("No pending batch transactions found for processing");
		}

		// Fetch RTGS + ZIPIT bank lists once per cycle to avoid repeated cache lookups per transaction.
		// ZIPIT children validate their beneficiary bank against the ZIPIT-eligible list, RTGS against RTGS.
		var rtgsBanks = authProfileService.getBanksByTranType(Optional.of(BankTranType.RTGS));
		var zipitBanks = authProfileService.getBanksByTranType(Optional.of(BankTranType.ZIPIT));

		// Batches are read once per cycle — the pre-approval short-circuit in the dispatch needs the
		// batch's entry validation mode, and reading it per child would trade an upstream call for a
		// DB query per child.
		Map<String, Batch> batchCache = new ConcurrentHashMap<>();

		// Serialize the entries whose dispatch debits ONE bank row at core banking — it row-locks
		// the debited account per posting (debit + balance check), so concurrent debits against one
		// row deadlock its DB under load (SQL Server 1205, deadlock victim), failing entries that
		// would have succeeded seconds apart. Two such rows: an INDIVIDUAL debit's source account,
		// and the bulk pool GL that EVERY bulk INTERNAL child pays out of as BULK_DISBURSEMENT
		// (bankers-realm sources each one from the bank-to-wallet suspense of its currency, whoever
		// the payer). Running those children in parallel deadlocked 90–250 lines of every payroll
		// run from 2026-08-16 to 2026-10-08, and a client re-uploading the rejects paid 113 people
		// twice. The rest keep the pool's full parallelism (each is its own group): the other BULK
		// children post nothing to core banking at dispatch — RTGS makes no bank call (the credit is
		// a later Trustlink notification), ZIPIT goes preApproved, BANK_TO_WALLET credits at Veengu —
		// and wallet-sourced entries debit at Veengu. Their WALLET_TO_BANK credit leg DOES post to
		// core banking, from the wallet-to-bank suspense; left parallel because deadlocks there have
		// been rare (a handful per payroll day, against hundreds on the bulk pool). The wallet test
		// is the SAME predicate processRequest routes on. The poller orders by
		// created ASC and grouping preserves that order within each serialized group.
		var transactionsByDispatchGroup = transactions.stream()
				.collect(Collectors.groupingBy(
						TransactionProcessor::dispatchGroupKey,
						LinkedHashMap::new, Collectors.toList()));

		var futures = transactionsByDispatchGroup.values().stream()
				.map(sameAccountGroup -> CompletableFuture.runAsync(
						() -> sameAccountGroup.forEach(transaction ->
								dispatchBatchTransaction(transaction, rtgsBanks, zipitBanks, batchCache)),
						batchExecutor))
				.toList();

		CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();

		if (!CollectionUtils.isEmpty(transactions)) {
			log.info("Pending batch transactions poller has completed");
		}
	}

	/**
	 * Serialization key for one dispatch cycle: bank-sourced INDIVIDUAL debits share their
	 * account's group, bulk INTERNAL children share their currency's bulk-pool group (both
	 * sequential); other BULK children and wallet-sourced entries each get their own group
	 * (parallel). A null debitMode counts as INDIVIDUAL — the conservative default; a blank
	 * source keys to "" and serializes, likewise conservative (sources are normally resolved by
	 * the verification poller before rows reach dispatch). The "bulk-pool:" prefix cannot collide
	 * with an account number.
	 */
	private static String dispatchGroupKey(Transaction transaction) {

		if (TransactionUtil.isWalletTransaction(transaction.getSourceAccount(), transaction.getCurrency())) {
			return transaction.getId();
		}
		if (DebitMode.BULK == transaction.getDebitMode()) {
			// Mirrors processRequest: only a bulk INTERNAL child posts to core banking at dispatch
			return ExtendedType.INTERNAL == transaction.getExtendedType()
					? "bulk-pool:" + transaction.getCurrency()
					: transaction.getId();
		}
		return Objects.toString(transaction.getSourceAccount(), "");
	}

	/**
	 * Dispatches ONE approved batch child to its rails. Fully self-contained per row — claim,
	 * validate, dispatch, persist — so a failure never disturbs the other entries in its
	 * same-account group; the group loop just moves to the next entry.
	 */
	private void dispatchBatchTransaction(Transaction transaction, List<BankDto> rtgsBanks,
	                                      List<BankDto> zipitBanks, Map<String, Batch> batchCache) {
		boolean processed = false;
		boolean claimed = false;
		// The entry was turned away by one of the checks below, so nothing was sent anywhere for it. That is the
		// one way out of here, short of a dispatch, that says for certain it was not paid.
		boolean failedItsOwnCheck = false;
		try {
			// Atomically claim the row before doing any dispatch work. On a multi-node cluster two
			// pollers can select the same approved rows; the claim flips AUTH_APPROVED/
			// BULK_DEBIT_APPROVED -> PROCESSING in one statement, so only the winning node (rowcount
			// 1) proceeds. A loser sees 0 and skips — no double debit, and no payable row wrongly
			// ERRORed by losing an optimistic-lock race mid-dispatch.
			if (transactionService.claimForProcessing(transaction.getId()) == 0) {
				log.debug("Batch transaction {} already claimed by another worker — skipping",
						transaction.getId());
				return;
			}
			claimed = true;
			transaction.setStatus(TranStatus.PROCESSING); // keep the in-memory copy in step with the claim

			// Resolve source account name if still missing (multi-source batches)
			if (!StringUtils.hasText(transaction.getSourceAccountName())
					&& StringUtils.hasText(transaction.getSourceAccount())) {
				if (!isSourceAccountValid(transaction)) {
					failedItsOwnCheck = true;
					return;
				}
			}

			//if internal, do account inquiry first, if fails do not process further
			if (TranType.TRANSFER == transaction.getType() &&
					(ExtendedType.INTERNAL == transaction.getExtendedType() ||
							ExtendedType.BANK_TO_WALLET == transaction.getExtendedType() ||
							ExtendedType.WALLET_TO_BANK == transaction.getExtendedType())) {

				if (isBeneficiaryPreVerified(transaction, batchCache)
						|| isBeneficiaryAccountValid(transaction)) {
					transactionService.processApprovedTransaction(transaction);
					processed = true;
				} else {
					failedItsOwnCheck = true;
				}
			} else {
				//process transaction — validate the beneficiary bank against the matching eligibility list
				var banks = ExtendedType.ZIPIT == transaction.getExtendedType() ? zipitBanks : rtgsBanks;
				if (isBeneficiaryBankValid(transaction, banks)) {
					transactionService.processApprovedTransaction(transaction);
					processed = true;
				}
			}
		} catch (Exception e) {
			transaction.setStatus(TranStatus.ERROR);
			transaction.setResponseCode(ResponseCodes.TRAN_PROCESSING_ERROR);
			transaction.setResponseDescription("Unexpected error occurred processing request");
			log.error("Error processing batch transaction {}", transaction.getBatchId(), e);
		} finally {
			// processApprovedTransaction already saves — only persist here for validation failures
			// and unexpected errors on a row WE claimed. Never save when the claim was lost
			// (claimed == false): the winning node owns the row and our stale copy would clobber it.
			// The claim left the row PROCESSING, and nothing else may have moved it since — that is
			// the state the save requires to find, or it drops the write instead of overlaying it.
			if (claimed && !processed) {
				// A BULK entry was paid for when its basket was debited. Turned away here — a beneficiary account
				// that is not there any more, in a batch whose entries are only checked now — its share is in the
				// bank's pool with nobody to pay it to. Queued BEFORE the entry's own save, as every refund is:
				// a refund row with no outcome yet is harmless, an outcome with no refund is money left behind.
				if (failedItsOwnCheck) {
					queueRefundOfAnEntryNeverSent(transaction);
				}
				transactionService.updateTransactionAsync(transaction, TranStatus.PROCESSING);
			}
		}
	}

	/**
	 * Hands a batch entry's money back when the entry failed one of this dispatcher's own checks after its basket
	 * was debited (BulkEntryRefund). Only an entry that is on record as finished and unpaid, and only while
	 * service-config.bulk-entry-refund-enabled is on; an unexpected error is not this — nobody knows what was
	 * sent before it.
	 */
	private void queueRefundOfAnEntryNeverSent(Transaction entry) {
		if (!BulkEntryRefund.fundedFromTheBanksPool(entry) || !BulkEntryRefund.finishedUnpaid(entry)) {
			return;
		}
		if (!serviceConfig.isBulkEntryRefundEnabled()) {
			// Not refunded one by one: nothing is queued and nothing is logged, as nothing ever was. But the entry
			// was never sent, so its share of the batch's debit IS owed — and that goes on its audit trail.
			auditEventPublisher.publish(RefundAudit.notAutomatic(entry, "A batch entry was turned away before it "
					+ "was sent (" + entry.getResponseCode() + "), after its batch had been debited. Its share of "
					+ "that debit is not handed back automatically: the customer is owed a manual refund of it"));
			return;
		}
		try {
			safTransactionService.post(BulkEntryRefund.pending(entry));
			log.info("Batch entry {} of batch {} failed before it was sent ({}) — its refund from the batch's debit "
					+ "is queued", entry.getId(), entry.getBatchId(), entry.getResponseCode());
		} catch (Exception e) {
			log.error("Batch entry {} of batch {} failed before it was sent, and its refund could not be queued — "
					+ "the customer is owed a manual refund of it", entry.getId(), entry.getBatchId(), e);
			auditEventPublisher.publish(RefundAudit.couldNotBeQueued(entry, "A batch entry was turned away before "
					+ "it was sent, and its refund could not be queued. If no refund appears for it, the customer is "
					+ "owed a manual refund of it"));
		}
	}

	/**
	 * A PRE_APPROVAL batch already verified this beneficiary in the verification poller — which also
	 * resolved the name and swapped an msisdn for the real account number, persisted by the same
	 * write that advanced the status — so the dispatch-time inquiry would ask core banking the same
	 * question again for every entry. POST_APPROVAL / NO_VALIDATION children still need it: that
	 * inquiry is what resolves their beneficiary details. The name check is a fallback for rows in
	 * unexpected states — a verified row always carries one.
	 */
	private boolean isBeneficiaryPreVerified(Transaction transaction, Map<String, Batch> batchCache) {

		if (!StringUtils.hasText(transaction.getBatchId())) {
			return false;
		}
		var batch = batchCache.computeIfAbsent(transaction.getBatchId(),
				id -> batchService.get(id).orElse(null));
		return batch != null
				&& BatchEntryValidationMode.PRE_APPROVAL == batch.getEntryValidationMode()
				&& StringUtils.hasText(transaction.getBeneficiaryName());
	}

	@Scheduled(fixedDelayString = "${app.job.schedule.pending-beneficicary-verification:2000}",
			initialDelayString = "2000")
	public void processPendingVerificationBatchTransactions() {

		//get batch transactions still pending processing (includes RTGS for multi-source verification)
		var transactions = transactionService.getPendingBatchTransactions(serviceConfig.getTranPollerLimit(),
				Arrays.asList(PENDING_VERIFICATION), Arrays.asList(INTERNAL, BANK_TO_WALLET,
						WALLET_TO_BANK, RTGS, ZIPIT));

		if (!CollectionUtils.isEmpty(transactions)) {
			log.info("Processing account verification of {} pending batch transaction(s)", transactions.size());
		} else {
			log.debug("No pending batch transactions found for account verification");
		}

		// Cache batch lookups to avoid repeated DB queries for transactions in the same batch
		Map<String, Batch> batchCache = new ConcurrentHashMap<>();

		var futures = transactions.stream().map(transaction -> CompletableFuture.runAsync(() -> {
			try {
				// Resolve source account name for multi-source batches
				boolean sourceValid = true;
				if (!StringUtils.hasText(transaction.getSourceAccountName())
						&& StringUtils.hasText(transaction.getSourceAccount())) {
					sourceValid = isSourceAccountValid(transaction);
				}

				if (!sourceValid) {
					return;
				}

				// Conditionally verify beneficiary based on batch's entry validation mode
				var batch = batchCache.computeIfAbsent(transaction.getBatchId(),
						id -> batchService.get(id).orElseThrow());

				boolean needsBeneficiaryVerification =
						BatchEntryValidationMode.PRE_APPROVAL == batch.getEntryValidationMode();

				if (needsBeneficiaryVerification) {
					if (isBeneficiaryAccountValid(transaction)) {
						transaction.setStatus(TranStatus.INITIATED);
					}
				} else {
					transaction.setStatus(TranStatus.INITIATED);
				}
			} catch (Exception e) {
				transaction.setStatus(TranStatus.ERROR);
				transaction.setResponseCode(ResponseCodes.TRAN_PROCESSING_ERROR);
				transaction.setResponseDescription("An error occurred while verifying account details");
				log.error("Error processing account verification for batch transaction {}", transaction.getBatchId(),
						e);
			} finally {
				// The row was loaded PENDING_VERIFICATION. If the initiator cancelled the batch while
				// this save waited in the queue, the row is CANCELLED and the save is dropped — it
				// used to write INITIATED straight back over the cancellation.
				transactionService.updateTransactionAsync(transaction, TranStatus.PENDING_VERIFICATION);
			}
		}, batchExecutor)).toList();

		CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();

		if (!CollectionUtils.isEmpty(transactions)) {
			log.info("Batch transactions account verification poller has completed");
		}

	}

	@Scheduled(fixedDelayString = "${app.job.schedule.batch-reporter:3000}", initialDelayString = "4500")
	public void processBatchReporter() {
		//get batches still processing
		var pendingBatches = batchService.geBatchesByStatuses(Arrays.asList(AUTH_APPROVED, PENDING_VERIFICATION,BULK_DEBIT_APPROVED));

		if (!CollectionUtils.isEmpty(pendingBatches)) {
			log.info("Processing reporting for {} batch(es)", pendingBatches.size());
		} else {
			log.debug("No scheduled batches found for reporting");
		}

		var futures = pendingBatches.stream().map(batch -> CompletableFuture.runAsync(() -> {
			try {
				// Self-heal orphaned children when an earlier syncBatchApproval was lost.
				// Why: syncBatchApproval is @Async and can silently fail, leaving children in
				// INITIATED / PENDING_BULK_DEBIT while the batch sits AUTH_APPROVED / BULK_DEBIT_APPROVED.
				// The underlying update queries filter on source status, so this is a no-op
				// when children are already in sync.
				if (AUTH_APPROVED == batch.getStatus() || BULK_DEBIT_APPROVED == batch.getStatus()) {
					transactionService.syncBatchApproval(batch);

					// A child whose dispatch finished (bank answer + processed stamp) but whose terminal
					// status write was lost sits PROCESSING, outside every summary bucket, and the batch
					// below can never reach successful + failed == total. Settle it so the count closes.
					// Logged as a warning per batch: each one is a write that should not have been lost.
					int settled = transactionService.settleAnsweredProcessingChildren(batch.getId());
					if (settled > 0) {
						log.warn("Settled {} answered-but-unfinished child(ren) of batch {} that were stuck in PROCESSING",
								settled, batch.getReference());
					}
				}

				//check if there is still pending transactions
				var batchTranSummary = transactionService.getBatchTransactionSummary(batch.getClientId(),
						batch.getId());

				if (batchTranSummary.getSuccessfulEntries() + batchTranSummary.getFailedEntries() == batchTranSummary.getTotalEntries()) {
					batch.setStatus(TranStatus.COMPLETED);
					batch.setResponseCode(ResponseCodes.TRAN_SUCCESS);
					batch.setResponseDescription("Batch processing has completed");
					//todo generate report and send to initiator
				} else if (PENDING_VERIFICATION == batch.getStatus() &&
						(batchTranSummary.getVerifiedEntries() + batchTranSummary.getFailedEntries() == batchTranSummary.getTotalEntries())) {

					if (batchTranSummary.getVerifiedEntries() > 0) {
						batch.setStatus(TranStatus.INITIATED);
					} else {
						batch.setStatus(TranStatus.COMPLETED);
						batch.setResponseCode(ResponseCodes.TRAN_SUCCESS);
						batch.setResponseDescription("Batch processing has completed");
					}
				}

			} catch (Exception e) {
				log.error("Error processing batch reporting for {}", batch.getId(), e);
			} finally {
				batchService.put(batch);
				recordBatchSettlement(batch);
			}
		}, batchExecutor)).toList();

		CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();

		if (!CollectionUtils.isEmpty(pendingBatches)) {
			log.info("Batch reporter poller has completed");
		}
	}

	@Scheduled(fixedDelayString = "${app.job.schedule.pending-bulk-debit-batches:4500}",
			initialDelayString = "6000")
	public void processPendingBulkDebitBatches() {
		//get batches still pending bulk debit
		var pendingBatches = batchService.geBatchesByStatuses(List.of(TranStatus.PENDING_BULK_DEBIT));

		if (!CollectionUtils.isEmpty(pendingBatches)) {
			log.info("Processing {} pending bulk debit batch(es)", pendingBatches.size());
		} else {
			log.debug("No pending bulk debit batches found for processing");
		}

		//process bulk debit
		var futures = pendingBatches.stream().map(batch -> CompletableFuture.runAsync(() -> {
			// Atomically claim the row before posting any debit. On a multi-node cluster only the worker
			// whose UPDATE matches the still-PENDING_BULK_DEBIT row wins (returns 1) and proceeds; every
			// other node sees 0 and skips, so the basket is debited exactly once. A crash after the claim
			// parks the batch in PROCESSING_BULK_DEBIT for back-office reconciliation (no auto-retry) —
			// same contract as the per-transaction claimForProcessing.
			if (batchService.claimForBulkDebit(batch.getId(), TranStatus.PENDING_BULK_DEBIT,
					TranStatus.PROCESSING_BULK_DEBIT) == 0) {
				log.info("Bulk debit batch {} already claimed by another worker — skipping", batch.getReference());
				return;
			}
			batch.setStatus(TranStatus.PROCESSING_BULK_DEBIT);   // keep the in-memory row in step with the DB claim
			try {
				// Heal any children stranded in INITIATED (a lost approval-time async sync) into
				// PENDING_BULK_DEBIT BEFORE computing the fundable amount, so they are BOTH debited (the
				// summary sums PENDING_BULK_DEBIT only — see P1-2) AND later dispatched. Doing this after the
				// debit instead would disburse them unfunded. Idempotent: no-op when nothing is stranded.
				transactionService.syncInitiatedChildrenToPendingBulkDebit(batch.getId(), batch.getApprovedBy());

				var batchSummary = transactionService.getBatchTransactionSummary(batch.getClientId(), batch.getId());

				// The basket debit must land in the SAME suspense the children are later paid out of, and
				// bankers-realm picks that suspense off the envelope — so the basket carries the batch's own
				// transfer type, not a generic bulk-debit one:
				//   ZIPIT    → ZimSwitch suspense; zimswitch credits each child from it (sent preApproved).
				//   RTGS     → RTGS suspense; the credit to the other bank is a Trustlink notification per child.
				//   INTERNAL → the bulk disbursement pool; bankers-realm pays each child out of it
				//              (BULK_DISBURSEMENT).
				var zipitBasket = BatchType.ZIPIT_TRANSFER == batch.getType();
				var rtgsBasket = BatchType.RTGS_TRANSFER == batch.getType();

				var basketExtendedType = zipitBasket ? ExtendedTypeDto.ZIPIT
						: rtgsBasket ? ExtendedTypeDto.RTGS
						: ExtendedTypeDto.INTERNAL_BULK_DEBIT;

				var tranRequest = TransactionDto.builder()
						.currency(batch.getCurrency())
						// Debit only the fundable (PENDING_BULK_DEBIT) sum, not the full original total —
						// per-entry rejected/failed children must not be charged (see P1-2 / DTO comment).
						.amount(TransactionUtil.getAmountInMinorCurrency(batchSummary.getBulkDebitAmount()))
						.sourceAccount(batch.getSourceAccount())
						.sourceAccountBranch(batch.getSourceAccountBranch())
						.messageType(MessageType.REQUEST)
						.paymentType(PaymentTypeDto.ACCOUNT)
						.reference(TransactionUtil.getStan())
						.narration(String.format("Bulk Debit - %s", batch.getReference()))
						.transactionType(TransactionTypeDto.TRANSFER)
						.extendedType(basketExtendedType)
						.additionalData(new HashMap<>())
						.build();

				if (batch.isImttWaived()) {
					tranRequest.getAdditionalData().put(IMTT_WAIVED, "TRUE");
					if (StringUtils.hasText(batch.getImttWaiverReason())) {
						tranRequest.getAdditionalData().put(IMTT_WAIVER_REASON, batch.getImttWaiverReason().trim());
					}
				}

				batch.setDebitReference(tranRequest.getReference());

				// processRequest routes every ZIPIT to zimswitch — correct for a child send, wrong for the
				// basket debit, which must reach bankers-realm to fund the suspense.
				var tranResponse = zipitBasket
						? transactionService.postZipitBulkDebit(tranRequest)
						: transactionService.processRequest(tranRequest, Optional.empty());
				batch.setUpstreamReference(tranResponse.getUpstreamReference());

				if (TransactionUtil.isSuccessful(tranResponse)) {
					batch.setStatus(BULK_DEBIT_APPROVED);
				} else {
					batch.setStatus(TranStatus.BULK_DEBIT_FAILED);
					batch.setResponseCode(tranResponse.getResponseCode());
					batch.setResponseDescription(tranResponse.getResponseDescription());
				}

			} catch (Exception e) {
				batch.setStatus(TranStatus.ERROR);
				batch.setResponseDescription("Unexpected error occurred processing bulk payment");
				log.error("Error processing bulk debit transaction for: {}", batch.getReference(), e);
			} finally {
				batchService.put(batch);
				recordBatchSettlement(batch);
				transactionService.syncBatchApproval(batch);
			}
		}, batchExecutor)).toList();

		CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
	}

	//todo add job for stale batches
	//batches without transactions - mark as invalid
	//batch with all transactions cancelled or rejected - mark as completed
	//batches not actioned in 2 weeks will be expired

	//todo add job for stale transactions
	//transactions not actioned in 2 weeks will be expired

	@Scheduled(fixedDelayString = "${app.jobschedule.saf-transactions:30000}", initialDelayString = "30000")
	public void processFailedTransactions() {

		log.debug("Failed transactions poller has started");
		// Transactions captured in the last two hours whose bank debit succeeded, whose wallet credit did not,
		// and that have no reversal row. This is the NET, not the mechanism: the dispatch itself writes the row
		// when the wallet platform declines a credit (TransactionServiceImpl.giveBackDeclinedBankToWallet), before
		// that answer is saved, because "captured in the last two hours" misses every payment that waited longer
		// than that for its approver. What is left for this job is a row the dispatch could not write.
		var failedTransactions = transactionService.getFailedTransactions(LocalDateTime.now().minusHours(2));

		if (!CollectionUtils.isEmpty(failedTransactions)) {
			log.info("Processing {} failed transaction(s) with no saf entries", failedTransactions.size());
		} else {
			log.debug("No failed transactions found for processing");
		}

		// This job's only output is a SAF (reversal) row. It never re-saves the transaction itself: the
		// query selects on the DEBIT/CREDIT codes, which processBankToWallet persists a beat BEFORE the
		// terminal status lands, so a row can be picked up here mid-dispatch — and saving that
		// snapshot back (as this job used to, every 30 s for 2 h) is what wrote PROCESSING over a
		// completed child and stuck its batch. The SAF is written on its own, keyed to the transaction.
		// The bank debit is now persisted before the wallet credit is sent, so a row is also seen here with
		// debit 000 and credit NULL while its credit is still in the air: a NULL credit code is in no
		// reversal list, and that is what keeps such a row (and an unanswered, held one) from a refund.
		var futures = failedTransactions.stream().map(transaction -> CompletableFuture.runAsync(() -> {
			try {
				// A held line's wallet credit may have landed, so its debit is never refunded from here. The
				// query already excludes it; this second guard keeps that true whatever the query becomes.
				if (WalletLegOutcome.isHeld(transaction)) {
					log.info("Transaction {} is awaiting its wallet outcome — no reversal", transaction.getReference());
					return;
				}
				// Nor is "still being processed" a refusal, WHATEVER the reversal lists say. The wallet's answer
				// is saved a beat before the line is marked held, so a line read in between is not held yet —
				// and a reversal written for it would be sent the moment the line was settled as paid.
				if (WalletLegOutcome.isInProgress(transaction.getCreditResponseCode())) {
					log.info("Transaction {}: the wallet platform is still processing its credit — no reversal",
							transaction.getReference());
					return;
				}
				//filter responses that need only credit reversal
				if (serviceConfig.getReverseDebitOnlyResponseCodes().contains(transaction.getCreditResponseCode())) {
					// A bulk entry's row is written ABORTED from here whatever the refund switch says. When entries
					// are refunded one by one (BulkEntryRefund) the refund is queued where the wallet's answer
					// arrives (processBankToWallet) and BEFORE that answer is saved, so this job never sees a
					// declined entry without its row — unless the row could not be written then. Queueing one
					// from here as well is how an entry would come by two refunds: this job has no claim, and two
					// schedulers reading the same entry would each write one.
					var debitSaf = debitReversal(transaction);
					var refundWasNeverQueued = false;
					if (SafType.BULK_DEBIT_REVERSAL == debitSaf.getType()) {
						if (serviceConfig.isBulkEntryRefundEnabled() && BulkEntryRefund.fundedFromTheBanksPool(transaction)) {
							debitSaf.setResponseDescription(BULK_ENTRY_REFUND_NOT_QUEUED);
							refundWasNeverQueued = true;
							log.error("Batch entry {} of batch {} ({} {}): the wallet declined its credit and no refund "
											+ "was queued for it — the customer is owed a manual refund of it",
									transaction.getId(), transaction.getBatchId(), transaction.getCurrency(),
									transaction.getAmount());
						} else {
							log.info("Bulk debit reversal skipped for transaction {} in batch {} - manual intervention required",
									transaction.getReference(), transaction.getBatchId());
						}
					}

					safTransactionService.post(debitSaf);
					if (refundWasNeverQueued) {
						// The row above is written off, so it records nothing by itself: this is its record. (Every
						// other row this job writes off was spoken for when the wallet's answer arrived.) Said only
						// once the row is THERE: until it is, this job finds the entry again every 30 seconds, and
						// would put the same sentence on its trail each time.
						auditEventPublisher.publish(RefundAudit.notAutomatic(transaction, "The wallet platform "
								+ "declined the batch entry's credit (" + transaction.getCreditResponseCode()
								+ ") and no refund was queued for it when that answer arrived. It is not queued "
								+ "now: the customer is owed a manual refund of it"));
					}
				} else if (serviceConfig.getReverseCreditResponseCodes().contains(transaction.getCreditResponseCode())) {
					//todo impl debit and credit reversal
				}
			} catch (Exception e) {
				log.error("Error processing failed transaction {}", transaction.getReference(), e);
			}
		}, batchExecutor)).toList();

		CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();

		if (!CollectionUtils.isEmpty(failedTransactions)) {
			log.info("Failed transactions poller has completed");
		}
	}

	@Scheduled(fixedDelayString = "${app.job.schedule.reversals:70000}", initialDelayString = "45000")
	public void processPendingReversals() {

		var safTransactions = safTransactionService.getTransactions(TranStatus.PENDING,
				serviceConfig.getTranPollerLimit());

		if (!CollectionUtils.isEmpty(safTransactions)) {
			log.info("Processing {} pending saf transaction(s)", safTransactions.size());
		} else {
			log.debug("No saf transactions found for processing");
		}

		// Set once a batch entry's refund could not be put to the bank in this run: the bank did not answer, could
		// not be reached, or a dispatch run was paying out of the pool. No more refunds are sent until the next
		// run. A refund the bank does not answer is ended for back office, never retried, so a bank that has
		// stopped answering would otherwise turn every queued refund into a manual one, 90 seconds at a time.
		var noMoreRefundsThisRun = new AtomicBoolean();

		safTransactions.forEach(safTransaction -> {
			if (SafType.BULK_DEBIT_REVERSAL == safTransaction.getType() && noMoreRefundsThisRun.get()) {
				return;   // untouched: not claimed, no try spent — it is first in line again next run
			}
			// Atomically claim before posting any reversal — on a multi-node cluster only the node that
			// flips PENDING → PROCESSING proceeds; losers skip, so an upstream reversal is posted at most
			// once per cycle (mirrors the per-transaction and bulk-debit claims). Every normal path below
			// resolves the row back to a terminal status or to PENDING (retry) via the DURABLE put() in
			// the finally, so it never stays PROCESSING; a crash after the claim parks it in PROCESSING
			// for reconciliation.
			if (safTransactionService.claimForReversal(safTransaction.getId(),
					TranStatus.PENDING, TranStatus.PROCESSING) == 0) {
				return;   // another node/cycle owns this row
			}
			var originalTran = safTransaction.getTransaction();
			try {
				// The original line is held awaiting its wallet outcome: the wallet leg may have executed, and a
				// refund on top of it pays twice. Hand the claim back without spending an attempt, so the
				// reversal still runs if the line is later settled as failed. The finally writes PENDING.
				if (WalletLegOutcome.isHeld(originalTran) || SingleLegOutcome.isHeld(originalTran)) {
					log.warn("Reversal {} deferred: transaction {} is awaiting its wallet outcome",
							safTransaction.getId(), originalTran.getReference());
					safTransaction.setStatus(TranStatus.PENDING);
					return;
				}
				// A payment that reads PAID is never reversed, however its row came to be here: giving the money
				// back on top of a payment that went through pays twice. Ended for back office, not retried.
				if (TranStatus.COMPLETED == originalTran.getStatus()
						&& ResponseCodes.TRAN_SUCCESS.equals(originalTran.getResponseCode())) {
					safTransaction.setStatus(TranStatus.ABORTED);
					safTransaction.setResponseDescription(REVERSAL_OF_A_PAID_PAYMENT);
					log.error("Reversal {} NOT sent: transaction {} ({}) reads paid. Find out how its reversal came "
									+ "to be queued before refunding anything", safTransaction.getId(),
							originalTran.getId(), originalTran.getReference());
					return;
				}
				// A reversal queued at the dispatch exists a beat before its payment's own outcome is saved. Sent
				// in that beat, the "given back" mark it leaves on the payment would be overwritten by that save.
				// So while the payment still reads PROCESSING, a row written moments ago waits a run, without
				// spending a try. Only a FRESH row: a payment left PROCESSING for good (its dispatch died) still
				// gets its money back.
				if (TranStatus.PROCESSING == originalTran.getStatus() && queuedMomentsAgo(safTransaction)) {
					log.info("Reversal {} waits a run: the outcome of transaction {} is still being written",
							safTransaction.getId(), originalTran.getReference());
					safTransaction.setStatus(TranStatus.PENDING);
					return;
				}
				if (serviceConfig.getMaxReversalAttempts() > safTransaction.getAttempts()) {
					// Count this attempt as exactly one — reversalWindowHours is a time-window config,
					// not a step size. The time gate lives on lastAttempt (set below).
					safTransaction.setAttempts(safTransaction.getAttempts() + 1);
					safTransaction.setLastAttempt(LocalDateTime.now());

					switch (safTransaction.getType()) {
						case DEBIT_REVERSAL -> {
							var reversal = getReversalReversal(originalTran);
							if (ExtendedType.BANK_TO_WALLET == originalTran.getExtendedType()) {
								var reversalResponse = bankersRealmClient.postTransaction(reversal);
								mapSafResponse(reversalResponse, safTransaction, serviceConfig);
								if (TransactionUtil.isSuccessful(reversalResponse)) {
									recordDebitGivenBack(originalTran);
								} else {
									reportReversalClosedUnpaid(safTransaction, originalTran);
								}
							} else if (ExtendedType.WALLET_TO_BANK == originalTran.getExtendedType()) {
								reverseWalletDebit(safTransaction, originalTran);
							}
						}
						case BULK_DEBIT_REVERSAL -> {
							if (!refundBulkEntry(safTransaction, originalTran)) {
								noMoreRefundsThisRun.set(true);
							}
						}
						default -> safTransaction.setResponseDescription("Invalid saf type: " + safTransaction.getType());
					}
				} else {
					safTransaction.setStatus(TranStatus.ABORTED);
					safTransaction.setResponseDescription(String.format("Reversal aborted, max attempt limit of %s reached",
							serviceConfig.getMaxReversalAttempts()));
					if (SafType.BULK_DEBIT_REVERSAL == safTransaction.getType()) {
						// only a refund that never once reached the bank gets here: nothing was sent, nothing is back
						log.error("Batch entry {} of batch {} ({} {}): its refund could not be sent in {} tries — the "
										+ "customer is owed a manual refund of it", originalTran.getId(),
								originalTran.getBatchId(), originalTran.getCurrency(), originalTran.getAmount(),
								serviceConfig.getMaxReversalAttempts());
					} else {
						// A reversal the upstream kept refusing, or could not be reached for. It was queued because
						// the customer is owed this money; giving up on it silently leaves it unseen. But a try
						// whose answer was lost may have gone through, so this does not say the refund is still
						// owed: it says whose records to look at first, as the payment's audit record does.
						log.error("Reversal {} of transaction {} ({}) was not carried out in {} tries and is "
										+ "abandoned (last answer: {}). Check the {} records before refunding by hand: "
										+ "a try whose answer was lost may have gone through",
								safTransaction.getId(), originalTran.getId(), originalTran.getReference(),
								serviceConfig.getMaxReversalAttempts(),
								StringUtils.hasText(safTransaction.getResponseCode())
										? safTransaction.getResponseCode() : "none",
								ExtendedType.WALLET_TO_BANK == originalTran.getExtendedType()
										? "wallet platform's" : "bank's");
					}
				}
			} catch (Exception e) {
				// Only a row this run has decided nothing about. Once it has been ended — or marked, before the
				// request went, as possibly sent — what is written on it is the one thing that stops the refund
				// being made again by hand, and "Error processing request" would replace it on the row and on
				// the payment's audit trail alike.
				if (TranStatus.PENDING == safTransaction.getStatus()) {
					safTransaction.setResponseDescription("Error processing request");
				}
				log.error("Error processing saf transaction with reference {}",
						safTransaction.getTransaction().getReference(), e);
			} finally {
				// Durable write (not the lossy updateAsync): a lost async write would leave a claimed
				// row stuck in PROCESSING and never re-polled. put() persists the resolved status —
				// terminal (COMPLETED/ABORTED) or back to PENDING to retry next cycle.
				// The ORIGINAL transaction is deliberately not re-saved: the copy hanging off the SAF is a
				// snapshot from whenever the SAF page was loaded. The one thing a reversal changes on it —
				// that its debit was given back — is written on its own (recordDebitGivenBack).
				try {
					safTransactionService.put(safTransaction);
				} finally {
					// How the refund ENDED, on the payment's own audit trail: made, or over without the money
					// being seen to go back. Nothing while the row still waits. Said after the row's own save,
					// and even if that save fails: what the upstream answered is what happened to the money,
					// whether or not this row could be written — and a refund that WAS made must not be left
					// looking as if it never ended.
					auditEventPublisher.publish(RefundAudit.ended(safTransaction));
				}
			}
		});

	}

//	@Scheduled(fixedDelayString = "${app.job.schedule.bulk-debit-reversals:900000}", initialDelayString = "600000")
	public void processPendingBulkDebitReversals() {

		var safTransactions = safTransactionService.getTransactions(TranStatus.INITIATED,
				serviceConfig.getTranPollerLimit());

		if (!CollectionUtils.isEmpty(safTransactions)) {
			log.info("Processing {} pending bulk debit saf transaction(s)", safTransactions.size());
		} else {
			log.debug("No bulk debit saf transactions found for processing");
		}

		Map<String, BigDecimal> totalAmountByBatch = safTransactions.stream()
				.map(SafTransaction::getTransaction)
				.filter(tran -> tran.getBatchId() != null)
				.collect(Collectors.groupingBy(
						Transaction::getBatchId,
						Collectors.reducing(BigDecimal.ZERO, Transaction::getAmount, BigDecimal::add)
				));

		totalAmountByBatch.forEach((batchId, totalAmount) -> {
			try {
				var batch = batchService.get(batchId).orElseThrow(() -> new IllegalArgumentException("Batch not found for ID: " + batchId));
				var tranRequest = TransactionDto.builder()
						.currency(batch.getCurrency())
						.amount(TransactionUtil.getAmountInMinorCurrency(totalAmount))
						.destinationAccount(batch.getSourceAccount())
						.sourceAccountBranch(batch.getSourceAccountBranch())
						.messageType(MessageType.REQUEST)
						.paymentType(PaymentTypeDto.ACCOUNT)
						.reference(batch.getDebitReference())
						.narration(String.format("Bulk Debit Reversal - %s", batch.getReference()))
						.transactionType(TransactionTypeDto.TRANSFER)
						.extendedType(ExtendedTypeDto.INTERNAL_BULK_CREDIT)
						.additionalData(new HashMap<>())
						.build();

				var reversalResponse = transactionService.processRequest(tranRequest, Optional.empty());
				safTransactions.stream()
						.filter(safTran -> batchId.equals(safTran.getTransaction().getBatchId()))
						.forEach(safTransaction -> {
							mapSafResponse(reversalResponse, safTransaction, serviceConfig);
							safTransactionService.updateAsync(safTransaction);
						});
			} catch (Exception e) {
				log.error("Failed to process batch reversal for {}: {}", batchId, e.getMessage(), e);
			}
		});
	}

	@Scheduled(fixedDelayString = "${app.job.schedule.zipit-status-check:60000}", initialDelayString = "30000")
	public void reconcileProcessingZipitTransactions() {

		// PROCESSING is already the in-flight state for ZIPIT (no distinct claim status like the batch
		// dispatch path), so guard the whole run with a cluster-wide lock — only one node sends ENQUIRYs
		// and writes status per cycle. A node that misses the lock skips and retries next cycle.
		FencedLock lock = hazelcastInstance.getCPSubsystem().getLock("zipit-reconciliation-poller");
		if (!lock.tryLock()) {
			log.debug("ZIPIT reconciliation poller is running on another instance — skipping this cycle");
			return;
		}
		try {
			// Only re-check sends past the grace window — the synchronous two-leg call needs time to land
			// before an ENQUIRY is meaningful.
			var olderThan = LocalDateTime.now().minusMinutes(serviceConfig.getZipitReconciliationGraceMinutes());
			var transactions = transactionService.getProcessingZipitTransactions(olderThan,
					serviceConfig.getTranPollerLimit());

			if (CollectionUtils.isEmpty(transactions)) {
				log.debug("No processing ZIPIT transactions found for reconciliation");
				return;
			}

			log.info("Reconciling {} processing ZIPIT transaction(s)", transactions.size());

			// Sequential under the single lock — reconciliation is low-volume and each ENQUIRY is a quick
			// read; the service settles/persists each row atomically (ENQUIRY is safe to repeat).
			transactions.forEach(transaction -> {
				try {
					transactionService.reconcileZipitTransaction(transaction);
				} catch (Exception e) {
					log.error("Error reconciling ZIPIT transaction {}", transaction.getReference(), e);
				}
			});
		} finally {
			lock.unlock();
		}
	}

	/**
	 * Asks the wallet platform what became of each held wallet line (WalletLegOutcome) and settles it on a
	 * verdict. Claim-then-process per row, no cluster lock: the claim counts the attempt and stamps
	 * {@code updated}, so only the node whose claim lands enquires a row this interval. The enquiry is
	 * read-only and every settle write is guarded on the line still being held, so a crash after the claim
	 * costs one attempt and nothing else — and since the claim never changes status, there is nothing for a
	 * stale sweeper to release.
	 */
	@Scheduled(fixedDelayString = "${app.job.schedule.wallet-outcome-check:60000}", initialDelayString = "40000")
	public void reconcileHeldWalletTransactions() {

		if (!serviceConfig.isWalletOutcomeEnquiryEnabled()) {
			return;
		}

		var now = LocalDateTime.now();
		var notEnquiredSince = now.minusSeconds(serviceConfig.getWalletOutcomeEnquiryIntervalSeconds());
		var transactions = transactionService.getHeldWalletTransactions(notEnquiredSince,
				serviceConfig.getTranPollerLimit());

		if (CollectionUtils.isEmpty(transactions)) {
			log.debug("No held wallet transactions due an enquiry");
			return;
		}
		log.info("Enquiring {} held wallet transaction(s)", transactions.size());

		transactions.forEach(transaction -> {
			try {
				if (transactionService.claimHeldWalletEnquiry(transaction.getId(), notEnquiredSince, now) == 0) {
					return;   // another node or cycle has it
				}
				var settled = transactionService.reconcileHeldWalletTransaction(transaction);
				// The candidate query stops at the cap, so this is the line's last enquiry and the alert fires once.
				if (settled.isEmpty()
						&& transaction.getReconciliationAttempts() + 1 >= serviceConfig.getWalletOutcomeEnquiryMaxAttempts()) {
					log.error("Wallet transaction {} ({}) still unresolved after {} enquiries — no longer checked "
									+ "automatically; back office must settle it",
							transaction.getId(), transaction.getReference(), transaction.getReconciliationAttempts() + 1);
				}
			} catch (Exception e) {
				log.error("Error enquiring held wallet transaction {}", transaction.getReference(), e);
			}
		});
	}

	/**
	 * Asks utility-aggregator what became of each held utility payment (UtilityPaymentOutcome) and settles it on
	 * a definitive answer — the same claim-then-process as reconcileHeldWalletTransactions, no cluster lock. Only
	 * the enquiry is ever repeated; the payment is never re-posted.
	 */
	@Scheduled(fixedDelayString = "${app.job.schedule.utility-outcome-check:60000}", initialDelayString = "50000")
	public void reconcileHeldUtilityPayments() {

		if (!serviceConfig.isUtilityOutcomeEnquiryEnabled()) {
			return;
		}

		var now = LocalDateTime.now();
		var heldBefore = now.minusMinutes(serviceConfig.getUtilityOutcomeEnquiryGraceMinutes());
		var notEnquiredSince = now.minusMinutes(serviceConfig.getUtilityOutcomeEnquiryIntervalMinutes());
		var payments = transactionService.getHeldUtilityPayments(heldBefore, notEnquiredSince,
				serviceConfig.getTranPollerLimit());

		if (CollectionUtils.isEmpty(payments)) {
			log.debug("No held utility payments due an enquiry");
			return;
		}
		log.info("Enquiring {} held utility payment(s)", payments.size());

		payments.forEach(payment -> {
			try {
				if (transactionService.claimHeldUtilityEnquiry(payment.getId(), heldBefore, notEnquiredSince, now) == 0) {
					return;   // another node or cycle has it
				}
				var settled = transactionService.reconcileHeldUtilityPayment(payment);
				// The candidate query stops at the cap, so this is the payment's last enquiry and the alert fires
				// once. A first "outcome unknown" raises the count AFTER this snapshot was read, so it is silent
				// here and the alert comes with the one enquiry it leaves.
				if (settled.isEmpty()
						&& payment.getReconciliationAttempts() + 1 >= serviceConfig.getUtilityOutcomeEnquiryMaxAttempts()) {
					log.error("Utility payment {} ({}) still unconfirmed after {} enquiries — no longer checked "
									+ "automatically; back office must settle it",
							payment.getId(), payment.getReference(), payment.getReconciliationAttempts() + 1);
				}
			} catch (Exception e) {
				log.error("Error enquiring held utility payment {}", payment.getReference(), e);
			}
		});
	}

	@Schedules({
			@Scheduled(cron = "0 */5 9-11 ? * MON-FRI"),  // Every 5 min 9-11 AM
			@Scheduled(cron = "0 10 12 ? * MON-FRI")      // RTGS cut-off at 12:10 PM
	})
	public void processPendingSwiftMessages() {

		// SWIFT messages claim on notificationStatus, which has no intermediate "in-flight" value, so
		// there is no per-row atomic claim to lean on (unlike the batch dispatch path). Guard the whole
		// run with a cluster-wide lock instead: only one node posts SWIFT notifications per cycle, so two
		// Hazelcast members can't both submit the same MT message. A node that doesn't get the lock skips
		// this cycle and tries the next.
		FencedLock lock = hazelcastInstance.getCPSubsystem().getLock("swift-message-poller");
		if (!lock.tryLock()) {
			log.debug("Swift message poller is running on another instance — skipping this cycle");
			return;
		}
		try {
			// The MON-FRI cron already suppresses weekends; this adds the holidays it cannot see.
			// Entries stay at notificationStatus=PENDING and go out on the next business-day run —
			// the same queue point and the same release path weekends have always used.
			if (!isBusinessDay()) {
				log.info("RTGS holiday — outbound swift notifications held for the next business day");
				return;
			}
			processPendingSwiftMessagesLocked();
		} finally {
			lock.unlock();
		}
	}

	/** Fail-open, asked fresh every run — see {@link BusinessDayGate}. */
	private boolean isBusinessDay() {
		return BusinessDayGate.isBusinessDay(holidayService);
	}

	private void processPendingSwiftMessagesLocked() {

		//get swift message still pending processing
		var transactions = transactionService.getPendingSwiftTransactions(serviceConfig.getTranPollerLimit());

		if (!CollectionUtils.isEmpty(transactions)) {
			log.info("Processing {} pending swift transaction(s)", transactions.size());
		} else {
			log.debug("No pending swift transactions found for processing");
		}

		var futures = transactions.stream().map(transaction -> CompletableFuture.runAsync(() -> {
			// Only notification fields change below; the save at the end must find the row's status
			// exactly as it was loaded, or it drops the write rather than overlay a stale copy.
			var statusAtLoad = transaction.getStatus();
			try {
				var participantOptional = participantService.get(transaction.getClientId());

				// Check if transaction requires manual review (STP control)
				// Skip check if already reviewed and approved (notificationReviewedBy is set)
				if (participantOptional.isPresent() &&
						BACK_OFFICE != participantOptional.get().getParticipantType() &&
						!StringUtils.hasText(transaction.getNotificationReviewedBy()) &&
						backOfficeRtgsService.requiresManualReview(transaction, participantOptional.get())) {
					flagForManualReview(transaction, participantOptional.get());
					return;
				}

				var tranRequest = TransactionDto.builder()
						.currency(transaction.getCurrency())
						.amount(TransactionUtil.getAmountInMinorCurrency(transaction.getAmount()))
						.sourceAccount(transaction.getSourceAccount())
						.sourceAccountBranch(transaction.getSourceAccountBranch())
						.destinationAccount(transaction.getBeneficiaryAccount())
						.destinationInstitution(transaction.getBeneficiaryBankId())
						.messageType(MessageType.NOTIFICATION)
						.paymentType(PaymentTypeDto.NONE)
						.reference(transaction.getReference())
						.narration(transaction.getNarration())
						.transactionType(TransactionTypeDto.valueOf(transaction.getType().name()))
						.extendedType(ExtendedTypeDto.valueOf(transaction.getExtendedType().name()))
						.additionalData(new HashMap<>())
						.build();

				if (participantOptional.isPresent() && BACK_OFFICE != participantOptional.get().getParticipantType()) {
					tranRequest.getAdditionalData().put(SENDER_FULL_NAME, participantOptional.get().getName());
				} else {
					tranRequest.getAdditionalData().put(SENDER_FULL_NAME, transaction.getSourceAccountName());
				}

				tranRequest.getAdditionalData().put(RECEIVER_FULL_NAME, transaction.getBeneficiaryName());
				tranRequest.getAdditionalData().put(RECEIVER_BANK_NAME, transaction.getBeneficiaryBankName());
				tranRequest.getAdditionalData().put(RECEIVER_BANK_SWIFT_CODE,
						transaction.getBeneficiaryBankSwiftCode());

				var tranResponse = trustlinkClient.postTransaction(tranRequest);

				if (TransactionUtil.isSuccessful(tranResponse) || "094".equalsIgnoreCase(tranResponse.getResponseCode())) {
					transaction.setNotificationReference(tranResponse.getUpstreamReference());
					transaction.setNotificationStatus(NotificationStatus.SUBMITTED);
				}

			} catch (Exception e) {
				transaction.setNotificationResponseDescription("Unexpected error occurred processing notification");
				log.error("Error processing swift transaction {}", transaction.getReference(), e);
			} finally {
				transactionService.updateTransactionAsync(transaction, statusAtLoad);
			}
		}, batchExecutor)).toList();

		CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
	}

	/**
	 * Flag transaction for manual review and send notification email.
	 * Note: Does not save - the finally block in processPendingSwiftMessages handles the save.
	 */
	private void flagForManualReview(Transaction transaction,
	                                 zw.co.innbucks.online.banking.domain.model.Participant participant) {

		if (!participant.isRtgsStpEnabled()) {
			transaction.setNotificationReviewReasonCode(NotificationReviewReasonCode.PARTICIPANT_FLAGGED);
		} else {
			transaction.setNotificationReviewReasonCode(NotificationReviewReasonCode.AMOUNT_THRESHOLD);
		}

		transaction.setNotificationStatus(NotificationStatus.PENDING_REVIEW);

		// Note: Don't call updateTransactionAsync here - the finally block handles the save.
		// Calling it twice causes Hibernate session conflicts with lazy collections.

		sendReviewNotificationEmail(transaction, participant.getName());

		log.info("Transaction {} flagged for manual review: {}",
				transaction.getReference(), transaction.getNotificationReviewReasonCode());
	}

	/**
	 * Send email notification for flagged RTGS transaction.
	 */
	private void sendReviewNotificationEmail(Transaction transaction, String customerName) {

		var recipientLists = systemSettingService.getRecipients(RecipientList.RTGS_REVIEW_NOTIFICATION);
		var recipients = recipientLists.to();

		if (CollectionUtils.isEmpty(recipients)) {
			log.warn("No RTGS review notification recipients configured");
			return;
		}

		var ccRecipients = recipientLists.cc();

		String subject = String.format("RTGS Transaction Pending Review - %s", transaction.getReference());
		String body = getRtgsReviewNotificationEmailBody(transaction, customerName);

		try {
			if (CollectionUtils.isEmpty(ccRecipients)) {
				notificationService.sendEmail(recipients.toArray(new String[0]), subject, body, true);
			} else {
				notificationService.sendEmail(recipients.toArray(new String[0]),
						ccRecipients.toArray(new String[0]), subject, body, true);
			}
			log.debug("Review notification email sent for transaction {}", transaction.getReference());
		} catch (Exception e) {
			log.error("Failed to send review notification email for transaction {}: {}",
					transaction.getReference(), e.getMessage());
		}
	}

	private boolean isBeneficiaryBankValid(Transaction transaction, List<BankDto> rtgsBanks) {

		// Resolve the destination bank for real RTGS money by EXACT (normalised) name match, not a
		// substring contains(): "Standard" must not route to "Standard Chartered", and an ambiguous
		// name that matches more than one bank is rejected rather than silently taking findFirst().
		String target = normaliseBankName(transaction.getBeneficiaryBankName());
		var matches = rtgsBanks.stream()
				.filter(bankDto -> normaliseBankName(bankDto.getName()).equals(target))
				.toList();

		if (matches.size() == 1) {
			BankDto bank = matches.get(0);
			transaction.setBeneficiaryBankId(bank.getBin());
			transaction.setBeneficiaryBankName(bank.getName());
			transaction.setBeneficiaryBankSwiftCode(bank.getSwiftCode());
			return true;
		}

		if (matches.size() > 1) {
			log.warn("Ambiguous beneficiary bank '{}' matched {} banks for transaction {} — rejecting",
					transaction.getBeneficiaryBankName(), matches.size(), transaction.getReference());
		}
		transaction.setResponseCode(ResponseCodes.TRAN_INVALID);
		transaction.setStatus(TranStatus.COMPLETED);
		transaction.setProcessed(LocalDateTime.now());
		transaction.setReference(getReference(transaction));
		transaction.setResponseDescription("Beneficiary bank not valid");
		transaction.setNotificationStatus(NotificationStatus.NOT_REQUIRED);
		return false;
	}

	/** Lower-cases, trims, and collapses internal whitespace so bank names compare equal regardless
	 *  of casing or stray spacing. Null/blank normalises to "" — which matches no real bank. */
	static String normaliseBankName(String name) {
		if (!StringUtils.hasText(name)) {
			return "";
		}
		return name.trim().toLowerCase().replaceAll("\\s+", " ");
	}

	/**
	 * Resolves source account name via account inquiry for multi-source batch transactions.
	 * Sets sourceAccountName on success. Marks transaction as failed on error.
	 */
	private boolean isSourceAccountValid(Transaction transaction) {

		var accountResponse = transactionService.getAccountDetails(
				transaction.getSourceAccount(), Optional.ofNullable(transaction.getCurrency()));

		if (!Objects.isNull(accountResponse)
				&& !Objects.isNull(accountResponse.getResponseCode())
				&& accountResponse.getResponseCode().equalsIgnoreCase("000")) {

			transaction.setSourceAccountName(String.format("%s %s",
					accountResponse.getFirstName(), accountResponse.getLastName()));
			return true;
		} else {
			if (!Objects.isNull(accountResponse)
					&& StringUtils.hasText(accountResponse.getResponseDescription())) {
				transaction.setResponseCode(accountResponse.getResponseCode());
				transaction.setResponseDescription("Source account: " + accountResponse.getResponseDescription());
			} else {
				transaction.setResponseCode(ResponseCodes.TRAN_INVALID);
				transaction.setResponseDescription("Source account: Account not found");
			}
		}

		transaction.setStatus(TranStatus.COMPLETED);
		transaction.setProcessed(LocalDateTime.now());
		transaction.setReference(getReference(transaction));
		transaction.setNotificationStatus(NotificationStatus.NOT_REQUIRED);

		return false;
	}

	private boolean isBeneficiaryAccountValid(Transaction transaction) {

		//1. process linked account lookup
		var accountResponse = transactionService.getAccountDetails(transaction.getBeneficiaryAccount(), Optional.ofNullable(transaction.getCurrency()));

		//2. validate response
		if (!Objects.isNull(accountResponse)
				&& !Objects.isNull(accountResponse.getResponseCode())
				&& accountResponse.getResponseCode().equalsIgnoreCase("000")) {

			// 3. validate currency matches
			if (transaction.getCurrency() == accountResponse.getCurrency()) {
				transaction.setBeneficiaryName(String.format("%s %s", accountResponse.getFirstName(),
						accountResponse.getLastName()));

				if (Util.isMsisdn(transaction.getBeneficiaryAccount())) {
					transaction.setBeneficiaryMsisdn(transaction.getBeneficiaryAccount());
					transaction.setBeneficiaryAccount(accountResponse.getAccountNumber());
				}

				return true;
			} else {
				transaction.setResponseCode(ResponseCodes.TRAN_PROCESSING_ERROR);
				transaction.setResponseDescription("Beneficiary account: Cross currency is not allowed");
			}
		} else {
			if (!Objects.isNull(accountResponse)
					&& StringUtils.hasText(accountResponse.getResponseDescription())) {
				transaction.setResponseCode(accountResponse.getResponseCode());
				transaction.setResponseDescription("Beneficiary account: " + accountResponse.getResponseDescription());
			} else {
				transaction.setResponseCode(ResponseCodes.TRAN_INVALID);
				transaction.setResponseDescription("Beneficiary account: Account not found");
			}
		}

		transaction.setStatus(TranStatus.COMPLETED);
		transaction.setProcessed(LocalDateTime.now());
		transaction.setReference(getReference(transaction));
		transaction.setNotificationStatus(NotificationStatus.NOT_REQUIRED);

		return false;
	}

	/** Was this reversal row written moments ago — so that its payment's own outcome may not have been saved yet? */
	private static boolean queuedMomentsAgo(SafTransaction safTransaction) {
		return safTransaction.getCreated() != null
				&& safTransaction.getCreated().isAfter(LocalDateTime.now().minus(REVERSAL_ROW_IS_FRESH_FOR));
	}

	/**
	 * Marks the payment itself as having had its debit given back. On its own and by id, never by
	 * saving the copy in hand (see TransactionRepository.markDebitReversed). A failure here must not
	 * disturb the reversal's own record: the bank HAS given the money back, so the reversal is complete
	 * whatever happens to this note about it.
	 */
	private void recordDebitGivenBack(Transaction originalTran) {
		try {
			transactionService.markDebitReversed(originalTran.getId());
		} catch (Exception e) {
			log.error("The debit of {} was given back, but the transaction could not be marked as reversed",
					originalTran.getReference(), e);
		}
	}

	/**
	 * Hands ONE batch entry's money back: a payout of that entry's amount from the bank's bulk disbursement pool
	 * to the account its basket was debited from (BulkEntryRefund). The basket's debit is never reversed — that
	 * returns the entries that were paid too, which is why bulk debit reversals are otherwise still disabled:
	 * while service-config.bulk-entry-refund-enabled is off, and for every entry this cannot apply to (an RTGS
	 * or ZIPIT basket, a wallet-funded one), the row is aborted for back office exactly as it always was.
	 *
	 * <p>Sent ONCE, for an entry that has ONE refund on file. Payouts of a basket share its reference, so the
	 * bank cannot tell a repeat from a new payout, and a refund sent twice is paid twice. Only a clear "done"
	 * completes it, and only a request that provably never left is left PENDING for another try. A refusal, an
	 * unclear answer and silence all end here, ABORTED, with what happened on the row and an ERROR for back
	 * office — and so does anything nobody foresaw: the row is marked as sent BEFORE the request goes.
	 *
	 * <p>It is a posting on the pool's row at the bank, like every payout, and two postings there at once
	 * deadlock bankers-realm, which fails one of them (see dispatchGroupKey). So it is sent under the dispatch
	 * run's own lock: while a dispatch run holds it, on this node or another, the refund waits for the next
	 * run without spending a try, and while a refund holds it no dispatch run starts.
	 *
	 * @return false when the refund could not be put to the bank — it did not answer, could not be reached, or a
	 *         dispatch run was paying out of the pool — and the caller sends no more refunds in this run
	 */
	private boolean refundBulkEntry(SafTransaction safTransaction, Transaction queuedFor) {

		if (!serviceConfig.isBulkEntryRefundEnabled() || !BulkEntryRefund.fundedFromTheBanksPool(queuedFor)) {
			safTransaction.setStatus(TranStatus.ABORTED);
			safTransaction.setResponseDescription("Bulk debit reversals are disabled");
			log.info("Bulk debit reversal aborted for transaction {} - manual intervention required",
					queuedFor.getReference());
			return true;
		}

		// The entry as it is NOW. The copy hanging off the row is from whenever this page of rows was loaded —
		// minutes ago, when an earlier row waited out a timeout — and the entry's record is what says whether
		// this money is owed.
		var entry = transactionService.get(queuedFor.getId()).orElse(null);
		if (entry == null) {
			leaveBulkEntryRefundToBackOffice(safTransaction, queuedFor,
					"Not refunded automatically: the entry could not be read");
			return true;
		}

		// A refund is queued a beat BEFORE its entry's own outcome is saved, so the entry can still read
		// PROCESSING here. That is "not yet", not "no": the row waits for the next run. Each wait spends a try, so
		// the refund of an entry that never settles ends below, where back office sees it, instead of waiting
		// unseen for ever.
		if (TranStatus.PROCESSING == entry.getStatus()
				&& safTransaction.getAttempts() < serviceConfig.getMaxReversalAttempts()) {
			safTransaction.setStatus(TranStatus.PENDING);
			safTransaction.setResponseDescription("Waiting for the entry's outcome to be on record");
			log.info("Refund of batch entry {} of batch {} waits: the entry's outcome is not on record yet",
					entry.getId(), entry.getBatchId());
			return true;
		}

		// ONE refund per entry, ever. Nothing in the database stops a second row for the same entry (see
		// SafTransactionRepository.countByTransactionAndType), and nothing at the bank would tell its payout from
		// the first. So an entry with more than one row is refunded by none of them — whichever is read first.
		if (safTransactionService.countFor(entry.getId(), SafType.BULK_DEBIT_REVERSAL) > 1) {
			leaveBulkEntryRefundToBackOffice(safTransaction, entry, "Not refunded automatically: the entry has "
					+ "more than one refund on file, and a refund is only ever sent once");
			return true;
		}

		var batch = batchService.get(entry.getBatchId()).orElse(null);
		var refusal = BulkEntryRefund.refusal(entry, batch);
		if (refusal != null) {
			leaveBulkEntryRefundToBackOffice(safTransaction, entry, "Not refunded automatically: " + refusal);
			return true;
		}

		FencedLock dispatching = hazelcastInstance.getCPSubsystem().getLock(DISPATCH_LOCK);
		if (!dispatching.tryLock()) {
			// A dispatch run is paying out of the pool. That can go on for as long as a payroll takes, so the wait
			// is not counted as a try: the row is handed back exactly as it was claimed.
			safTransaction.setStatus(TranStatus.PENDING);
			safTransaction.setAttempts(Math.max(0, safTransaction.getAttempts() - 1));
			safTransaction.setResponseDescription("Waiting for a dispatch run to finish paying out of the pool");
			log.info("Refund of batch entry {} of batch {} waits: a dispatch run is paying out of the pool",
					entry.getId(), entry.getBatchId());
			return false;
		}
		try {
			return sendBulkEntryRefund(safTransaction, entry, batch);
		} finally {
			dispatching.unlock();
		}
	}

	/** The one request of a batch entry's refund, and what its answer — or the lack of one — does to the row. */
	private boolean sendBulkEntryRefund(SafTransaction safTransaction, Transaction entry, Batch batch) {

		// From here the request may reach the bank. The row is marked as SENT first, so that whatever happens
		// next — an error nobody foresaw included — the job's own save writes "sent, do not send again", never
		// the PENDING it was loaded with.
		safTransaction.setStatus(TranStatus.ABORTED);
		safTransaction.setResponseDescription(BULK_ENTRY_REFUND_OUTCOME_NOT_RECORDED);

		TransactionDto response;
		try {
			response = Objects.requireNonNull(
					bankersRealmClient.postTransaction(BulkEntryRefund.payout(entry, batch)), "no response");
		} catch (Exception e) {
			if (!SingleLegOutcome.mayHaveExecuted(e)) {
				// never left: nothing can have been paid, so this is the one failure that is tried again
				safTransaction.setStatus(TranStatus.PENDING);
				safTransaction.setResponseDescription("The refund could not be sent to the bank; it is tried again");
				log.warn("Refund of batch entry {} of batch {} could not be sent (try {} of {}): {}", entry.getId(),
						entry.getBatchId(), safTransaction.getAttempts(), serviceConfig.getMaxReversalAttempts(),
						e.toString());
				return false;
			}
			leaveBulkEntryRefundToBackOffice(safTransaction, entry, "The refund was sent to the bank and not "
					+ "answered. It is NOT sent again: check the bank's records before refunding by hand");
			return false;
		}

		safTransaction.setResponseCode(response.getResponseCode());
		if (TransactionUtil.isSuccessful(response)) {
			safTransaction.setStatus(TranStatus.COMPLETED);
			safTransaction.setResponseDescription(response.getResponseDescription());
			safTransaction.setUpstreamReference(response.getUpstreamReference());
			recordDebitGivenBack(entry);
			log.info("Batch entry {} of batch {} was not paid: its {} {} has been paid back to the batch's account",
					entry.getId(), entry.getBatchId(), entry.getCurrency(), entry.getAmount());
			return true;
		}
		leaveBulkEntryRefundToBackOffice(safTransaction, entry, "The bank answered the refund "
				+ response.getResponseCode() + (StringUtils.hasText(response.getResponseDescription())
				? " (" + response.getResponseDescription() + ")" : "") + ". It is NOT sent again");
		return true;
	}

	private void leaveBulkEntryRefundToBackOffice(SafTransaction safTransaction, Transaction entry, String why) {
		safTransaction.setStatus(TranStatus.ABORTED);
		safTransaction.setResponseDescription(why);
		// Not "the customer is owed a refund": several of these reasons do not show the money is still out (the
		// refund was sent and not answered; the entry's money "has already been handed back"). What is true of
		// all of them is that nothing more is sent, and that the bank's records are to be looked at first —
		// which is what the entry's audit record says (RefundAudit.ended).
		log.error("Batch entry {} of batch {} ({} {}): {} — its refund is back office's now{}", entry.getId(),
				entry.getBatchId(), entry.getCurrency(), entry.getAmount(), why,
				why.endsWith("by hand") ? "" : ": check the bank's records before refunding it by hand");
	}

	/**
	 * Gives a wallet-to-bank's wallet debit back: its bank credit is known not to have happened (the bank
	 * refused it with a listed answer, or back office established it), so the wallet platform is asked to
	 * reverse the withdrawal. The mirror of the bank-to-wallet branch above, with the same retries and the
	 * same final codes.
	 *
	 * <p>Nothing is sent while service-config.wallet-debit-reversal-enabled is off. A row queued before the
	 * switch was turned off is aborted, not left pending: pending rows share one page with every other
	 * reversal, and a refund nobody will send must be visible as back office's, not wait unseen.
	 */
	private void reverseWalletDebit(SafTransaction safTransaction, Transaction originalTran) {
		if (!serviceConfig.isWalletDebitReversalEnabled()) {
			safTransaction.setStatus(TranStatus.ABORTED);
			safTransaction.setResponseDescription("Wallet debit reversals are switched off");
			log.error("Wallet debit reversal for transaction {} aborted: reversals are switched off — the customer "
					+ "is owed a manual refund", originalTran.getReference());
			return;
		}
		var reversalResponse = walletClient.postTransaction(
				getWalletDebitReversal(originalTran, serviceConfig.getWalletToBankParticipantId()));
		mapSafResponse(reversalResponse, safTransaction, serviceConfig);
		if (TransactionUtil.isSuccessful(reversalResponse)) {
			recordDebitGivenBack(originalTran);
		} else {
			reportReversalClosedUnpaid(safTransaction, originalTran);
		}
	}

	/**
	 * A reversal that the upstream answered with one of service-config.reversal-final-response-codes is closed —
	 * never tried again — although this request gave no money back. That is right for an answer such as "already
	 * reversed", and wrong to leave unseen for any other: so it is said, with the answer, where back office will
	 * see it. (A refusal that is not final is tried again, and reported when its tries run out.)
	 */
	private void reportReversalClosedUnpaid(SafTransaction safTransaction, Transaction originalTran) {
		if (TranStatus.COMPLETED == safTransaction.getStatus()) {
			log.error("Reversal {} of transaction {} ({}) was closed on the answer {} ({}) and is not tried again. "
							+ "This request gave no money back: check the upstream's records, and refund by hand "
							+ "unless they show it was already returned", safTransaction.getId(), originalTran.getId(),
					originalTran.getReference(), safTransaction.getResponseCode(),
					safTransaction.getResponseDescription());
		}
	}

	/**
	 * The reversal of a wallet-to-bank's wallet debit, as the wallet platform is asked for it: the WITHDRAWAL leg
	 * as processWalletToBank sent it — same wallet, amount and participant — marked REVERSAL. The original is
	 * named twice: by our reference, and by the platform's own reference for the debit (kept in debitReference:
	 * the debit answer's upstreamReference, or the consent id of a debit first answered "still being processed").
	 * The second is null when the debit was never answered and back office confirmed it by hand; the platform
	 * must then find the debit by our reference alone, which is one line's because bulk lines are never reversed.
	 */
	public static TransactionDto getWalletDebitReversal(Transaction originalTran, String participantId) {

		return TransactionDto.builder()
				.amount(TransactionUtil.getAmountInMinorCurrency(originalTran.getAmount()))
				.currency(originalTran.getCurrency())
				.sourceAccount(originalTran.getSourceAccount())
				.destinationAccount(originalTran.getBeneficiaryAccount())
				.participantId(participantId)
				.narration("Reversal")
				.reference(String.format("rev-%s", originalTran.getReference()))
				.originalReference(originalTran.getReference())
				.originalUpstreamReference(originalTran.getDebitReference())
				.paymentType(PaymentTypeDto.ACCOUNT)
				.messageType(MessageType.REVERSAL)
				.transactionType(TransactionTypeDto.WITHDRAWAL)
				.extendedType(ExtendedTypeDto.WALLET_TO_BANK)
				.additionalData(new HashMap<>())
				.build();
	}

	public static TransactionDto getReversalReversal(Transaction originalTran) {

		return TransactionDto.builder()
				.amount(TransactionUtil.getAmountInMinorCurrency(originalTran.getAmount()))
				.currency(originalTran.getCurrency())
				.sourceAccount(originalTran.getSourceAccount())
				.narration("Reversal")
				.reference(String.format("rev-%s", originalTran.getReference()))
				.originalReference(originalTran.getReference())
				.paymentType(PaymentTypeDto.ACCOUNT)
				.messageType(MessageType.REVERSAL)
				.transactionType(TransactionTypeDto.valueOf(originalTran.getType().name()))
				.extendedType(ExtendedTypeDto.valueOf(originalTran.getExtendedType().name()))
				.additionalData(new HashMap<>())
				.build();
	}

}
