package zw.co.innbucks.online.banking.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.dto.BatchTransactionSummary;
import zw.co.innbucks.online.banking.domain.dto.OnlineBankingActivity;
import zw.co.innbucks.online.banking.domain.dto.StandingOrderExecutionSummary;
import zw.co.innbucks.online.banking.domain.dto.TransactionSummary;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.NotificationStatus;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.util.WalletLegOutcome;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TransactionRepository extends JpaCrudRepository<Transaction> {

	// True if the client still has any transaction in a non-terminal state. Excludes the terminal set
	// (COMPLETED/REJECTED/CANCELLED/EXPIRED/ERROR/ABORTED) rather than listing the intermediates, so a
	// future intermediate status is caught automatically. Used to refuse corporate→individual conversion
	// while money is mid-flight — an in-flight transfer would be orphaned when auth drops to SIMPLE.
	boolean existsByClientIdAndStatusNotIn(String clientId, Collection<TranStatus> statuses);

	Page<Transaction> findAllByClientIdAndBatchIdIsNull(String clientId, Pageable pageable);

	@Query("SELECT t FROM Transaction t WHERE t.clientId = :clientId AND t.batchId IS NULL AND (" +
			"LOWER(t.reference) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(t.narration) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(t.beneficiaryAccount) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(t.beneficiaryName) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(t.beneficiaryBankName) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\')")
	Page<Transaction> searchClientTransactions(@Param("clientId") String clientId,
	                                           @Param("search") String search,
	                                           Pageable pageable);

	// Department-scoped variants — the back office transaction list filters by the viewer's
	// department. Used only when a department filter is required (see WebUtil.isGroupFilterRequired).
	Page<Transaction> findAllByClientIdAndGroupIdAndBatchIdIsNull(String clientId, String groupId, Pageable pageable);

	@Query("SELECT t FROM Transaction t WHERE t.clientId = :clientId AND t.groupId = :groupId AND t.batchId IS NULL AND (" +
			"LOWER(t.reference) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(t.narration) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(t.beneficiaryAccount) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(t.beneficiaryName) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(t.beneficiaryBankName) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\')")
	Page<Transaction> searchClientTransactionsByGroup(@Param("clientId") String clientId,
	                                                  @Param("groupId") String groupId,
	                                                  @Param("search") String search,
	                                                  Pageable pageable);

	/**
	 * A ZIMRA domestic-tax payment: the JPQL twin of TransactionServiceImpl.featureGate's answer
	 * ZIMRA_DOMESTIC_TAX (a PAYMENT, by a named provider that is not a mobile network, for the domestic
	 * tax product). Run against the back-office participant's rows it is "the bank's own tax payment".
	 * Every term is null-proofed so the whole predicate is TRUE or FALSE, never NULL: the history
	 * uses its negation for "an ordinary transfer", and a NULL there would hide the row from everyone.
	 */
	String BANK_TAX_PAYMENT = "(t.extendedType IS NOT NULL AND t.extendedType = 'PAYMENT' "
			+ "AND t.provider IS NOT NULL AND TRIM(t.provider) <> '' "
			+ "AND LOWER(t.provider) NOT IN ('econet', 'netone') "
			+ "AND t.providerProduct IS NOT NULL AND LOWER(t.providerProduct) = 'domestic_tax') ";

	// Every nullable parameter is CAST: PostgreSQL cannot type a null bind on its own, and H2 can, so
	// no unit test would catch one being removed.
	String BACK_OFFICE_LIST_FILTER = "t.clientId = :clientId AND t.batchId IS NULL "
			+ "AND (CAST(:groupId AS String) IS NULL OR t.groupId = CAST(:groupId AS String)) "
			+ "AND (CAST(:search AS String) IS NULL "
			+ "OR LOWER(t.reference) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%')) ESCAPE '\\' "
			+ "OR LOWER(t.narration) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%')) ESCAPE '\\' "
			+ "OR LOWER(t.beneficiaryAccount) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%')) ESCAPE '\\' "
			+ "OR LOWER(t.beneficiaryName) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%')) ESCAPE '\\' "
			+ "OR LOWER(t.beneficiaryBankName) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%')) ESCAPE '\\') ";

	/**
	 * The back-office Transactions history: ONE list holding the participant's ordinary transfers and its
	 * own tax payments, each kind returned only when the viewer may see it. The two halves are each
	 * other's complement, so with both flags on every row appears once, and with both off none does.
	 * The OR is parenthesised: loose, it would escape the participant and department filter.
	 */
	@Query("SELECT t FROM Transaction t WHERE " + BACK_OFFICE_LIST_FILTER
			+ "AND ((:includeTransfers = true AND NOT " + BANK_TAX_PAYMENT + ") "
			+ "OR (:includeBankTax = true AND " + BANK_TAX_PAYMENT + "))")
	Page<Transaction> searchBackOfficeTransactions(@Param("clientId") String clientId,
	                                               @Param("groupId") String groupId,
	                                               @Param("search") String search,
	                                               @Param("includeTransfers") boolean includeTransfers,
	                                               @Param("includeBankTax") boolean includeBankTax,
	                                               Pageable pageable);

	/** Bank tax payments not yet settled: awaiting approval, or dispatched with no final answer. */
	@Query("SELECT t FROM Transaction t WHERE t.clientId = :clientId AND t.batchId IS NULL AND " + BANK_TAX_PAYMENT
			+ "AND t.status IN ('INITIATED', 'PARTIALLY_APPROVED', 'AUTH_APPROVED', 'PROCESSING') "
			+ "ORDER BY t.created DESC")
	List<Transaction> findOpenBankTaxPayments(@Param("clientId") String clientId);

	Optional<Transaction> findFirstByIdAndClientId(String id, String clientId);

	Optional<Transaction> findFirstByIdAndBatchIdAndClientId(String id, String batchId, String clientId);

	// ORDER BY processed pushed into the query so report generation streams rows already sorted —
	// drops the in-memory Comparator that re-sorted the whole result set on the heap.
	List<Transaction> findAllByTypeAndExtendedTypeAndResponseCodeAndProcessedBetweenOrderByProcessedAsc(TranType type,
	                                                                                 ExtendedType extendedType,
	                                                                                 String responseCode,
	                                                                                 LocalDateTime startDateTime,
	                                                                                 LocalDateTime endDateTime);

	List<Transaction> findAllByTypeAndResponseCodeAndProcessedBetweenAndImttWaiverReasonOrderByProcessedAsc(TranType type,
	                                                                                     String responseCode,
	                                                                                     LocalDateTime startDateTime,
	                                                                                     LocalDateTime endDateTime,
	                                                                                     String imttWaiverReason);

	List<Transaction> findAllByStatusAndProcessedBetweenOrderByProcessedAsc(TranStatus status, LocalDateTime startDateTime,
	                                                           LocalDateTime endDateTime);

	List<Transaction> findAllByStatusInAndProcessedBetweenOrderByProcessedAsc(Collection<TranStatus> statuses,
	                                                           LocalDateTime startDateTime, LocalDateTime endDateTime);

	List<Transaction> findAllByClientIdAndBatchIdOrderByCreatedDesc(String clientId, String batchId);

	// The Failed Payments file. Called with statusNot = PROCESSING: a line still in flight (a held wallet
	// leg, a ZIPIT the switch has not settled) carries a non-"000" code but has NOT failed, and the file is
	// in batch-upload format, so listing it invites a re-upload that pays the beneficiary twice.
	List<Transaction> findAllByClientIdAndBatchIdAndResponseCodeNotAndStatusNotOrderByCreatedDesc(String clientId,
	                                                                                        String batchId,
	                                                                                        String responseCodeNot,
	                                                                                        TranStatus statusNot);

	List<Transaction> findAllByTypeAndExtendedTypeAndStatusAndResponseCodeAndNotificationStatus(TranType type,
	                                                                                            ExtendedType extendedType,
	                                                                                            TranStatus status,
	                                                                                            String responseCode,
	                                                                                            NotificationStatus notificationStatus,
	                                                                                            Pageable pageable);

	List<Transaction> findAllByBatchIdNotNullAndStatusInAndExtendedTypeInOrderByCreatedAsc(List<TranStatus> statuses,
	                                                                                     List<ExtendedType> types, Pageable pageable);

	// ZIPIT reconciliation: ZIPIT sends still PROCESSING (async 009 / timeout / unknown code) past the
	// grace window, oldest first, so the poller settles them via ENQUIRY. Covers single transfers and
	// batch / standing-order children alike (no batchId filter). Rows that have exhausted their enquiries
	// are excluded — parked for manual back-office reconciliation — so an unresolvable send (zimswitch
	// answers 009 forever for DEBIT_FAILED) cannot hold the head of this oldest-first, page-limited queue
	// and starve newer PROCESSING sends.
	List<Transaction> findAllByStatusAndExtendedTypeAndUpdatedBeforeAndReconciliationAttemptsLessThanOrderByUpdatedAsc(
			TranStatus status, ExtendedType extendedType, LocalDateTime updatedBefore, int maxAttempts,
			Pageable pageable);

	// The reporter closes a batch only when successful + failed == total, so these buckets MUST partition
	// every child or the batch never completes. successful = COMPLETED with the bank's success code;
	// failed = any other terminal status, or COMPLETED with any other code — NULL included: a lost write
	// can leave the code blank, and in SQL NULL != '000' is not true, so the old form counted such a
	// child nowhere; pending = everything else BY EXCLUSION, so an in-flight PROCESSING/SUBMITTED child
	// (or a status added later) shows as pending on the batch page instead of vanishing from all three.
	@Query(" SELECT new zw.co.innbucks.online.banking.domain.dto.BatchTransactionSummary(" +
			"COALESCE(COUNT(t), 0), " +
			"COALESCE(SUM(t.amount), 0), " +
			"COALESCE(SUM(CASE WHEN t.status IN ('ERROR', 'CANCELLED', 'REJECTED', 'EXPIRED', 'ABORTED') " +
			"   OR (t.status = 'COMPLETED' AND COALESCE(t.responseCode, '') <> '000') " +
			"   THEN 1 ELSE 0 END), 0), " +
			"COALESCE(SUM(CASE WHEN t.status IN ('ERROR', 'CANCELLED', 'REJECTED', 'EXPIRED', 'ABORTED') " +
			"   OR (t.status = 'COMPLETED' AND COALESCE(t.responseCode, '') <> '000') " +
			"   THEN t.amount ELSE 0 END), 0), " +
			"COALESCE(SUM(CASE WHEN t.status = 'COMPLETED' AND t.responseCode = '000' " +
			"   THEN 1 ELSE 0 END), 0), " +
			"COALESCE(SUM(CASE WHEN t.status = 'COMPLETED' AND t.responseCode = '000' " +
			"   THEN t.amount ELSE 0 END), 0), " +
			"COALESCE(SUM(CASE WHEN t.status NOT IN ('COMPLETED', 'ERROR', 'CANCELLED', 'REJECTED', 'EXPIRED', 'ABORTED') " +
			"   THEN 1 ELSE 0 END), 0), " +
			"COALESCE(SUM(CASE WHEN t.status NOT IN ('COMPLETED', 'ERROR', 'CANCELLED', 'REJECTED', 'EXPIRED', 'ABORTED') " +
			"   THEN t.amount ELSE 0 END), 0), " +
			"COALESCE(SUM(CASE WHEN t.status = 'INITIATED' THEN 1 ELSE 0 END), 0), " +
			// bulkDebitAmount — fundable sum: ONLY children still in PENDING_BULK_DEBIT (what the bulk-debit
			// job disburses). Excludes rejected/failed entries so the debit matches the actual payout.
			"COALESCE(SUM(CASE WHEN t.status = 'PENDING_BULK_DEBIT' THEN t.amount ELSE 0 END), 0)) " +
			"FROM Transaction t WHERE t.batchId = :batchId and t.clientId = :clientId")
	BatchTransactionSummary getBatchTransactionSummary(@Param("clientId") String clientId,
	                                                   @Param("batchId") String batchId);

	/**
	 * Reads one row under a write lock, for a save that must first confirm the row is still in the
	 * state the caller last saw. A concurrent bulk UPDATE (claim, cancel, approval sync) then queues
	 * behind that save instead of being silently overwritten by it.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT t FROM Transaction t WHERE t.id = :id")
	Optional<Transaction> lockById(@Param("id") String id);

	/**
	 * Settles a batch child whose dispatch finished — the bank answered (responseCode) and the outcome was
	 * stamped (processed) — but whose terminal status write was lost or overwritten, leaving it
	 * PROCESSING. Such a child fell outside every summary bucket, so its batch never completed. ZIPIT is
	 * excluded: there PROCESSING with a code (009/096) IS the in-flight state, owned by the reconciliation
	 * poller. A wallet crossing left PROCESSING with the wallet platform's "still being processed" code
	 * (WalletLegOutcome.IN_PROGRESS_CODE) is excluded for the same reason: that pair IS a held line
	 * (WalletLegOutcome.isHeld), whose
	 * wallet leg may have executed — settling it would declare it finished, and failed, within seconds.
	 * So is a single-request transfer held on that code (SingleLegOutcome.isHeld): the bank may have paid it.
	 * Returns the number settled; the caller logs each one, because every one is a write that should not
	 * have been lost.
	 */
	@Modifying
	@Transactional
	@Query("UPDATE Transaction t SET t.status = 'COMPLETED' " +
			"WHERE t.batchId = :batchId AND t.status = 'PROCESSING' AND t.extendedType <> 'ZIPIT' " +
			"AND COALESCE(t.responseCode, '') <> '' AND t.processed IS NOT NULL " +
			"AND NOT (t.extendedType IN ('BANK_TO_WALLET', 'WALLET_TO_BANK', 'INTERNAL', 'OWN_ACCOUNT', 'RTGS') " +
			"AND t.responseCode = '" + WalletLegOutcome.IN_PROGRESS_CODE + "')")
	int settleAnsweredProcessingChildren(@Param("batchId") String batchId);

	/**
	 * A held wallet line (WalletLegOutcome.isHeld) in JPQL. Every write below repeats it in its WHERE, so a
	 * write lands only while the row is still held and returns 1 to the single caller that settled it: core's
	 * put() would overlay a stale snapshot whatever the row had become. Each write sets {@code updated}
	 * itself (a bulk UPDATE does not fire @UpdateTimestamp) from the caller's JVM clock.
	 */
	String HELD_WALLET_LINE = "t.status = 'PROCESSING' AND t.responseCode = '" + WalletLegOutcome.IN_PROGRESS_CODE
			+ "' AND t.extendedType IN ('BANK_TO_WALLET', 'WALLET_TO_BANK') AND t.deleted IS NULL ";

	// A held bank-to-wallet whose wallet credit is the open question — that is, NOT one whose bank debit still
	// is: such a line carries our own in-progress mark on the debit, its wallet credit has never been sent, and a
	// wallet verdict applied to it would call a transfer paid that never credited anyone.
	String BANK_DEBIT_CONFIRMED = "COALESCE(t.debitResponseCode, '') <> '" + WalletLegOutcome.IN_PROGRESS_CODE + "' ";

	// Only a line whose wallet leg is still the open question: a wallet-to-bank already claimed for its bank
	// credit is past the wallet's answer, and must never be enquired (and so never credited) again; a
	// bank-to-wallet still awaiting its bank debit has not reached the wallet at all.
	String AWAITING_WALLET_ANSWER = "AND ((t.extendedType = 'BANK_TO_WALLET' AND " + BANK_DEBIT_CONFIRMED + ") "
			+ "OR (t.extendedType = 'WALLET_TO_BANK' AND t.creditResponseCode IS NULL)) ";

	/**
	 * Held lines due an enquiry, oldest first. Only lines carrying the wallet platform's consent id
	 * (upstreamReference): a line held on our own read timeout has none, and its reference alone cannot pick
	 * out one line of a bulk batch, whose lines share it.
	 */
	@Query("SELECT t FROM Transaction t WHERE " + HELD_WALLET_LINE + AWAITING_WALLET_ANSWER +
			"AND t.upstreamReference IS NOT NULL AND TRIM(t.upstreamReference) <> '' " +
			"AND t.reconciliationAttempts < :maxAttempts AND t.updated < :updatedBefore ORDER BY t.updated ASC")
	List<Transaction> findHeldWalletLinesToEnquire(@Param("updatedBefore") LocalDateTime updatedBefore,
	                                               @Param("maxAttempts") int maxAttempts, Pageable pageable);

	/**
	 * A held utility payment (UtilityPaymentOutcome.isHeld) in JPQL. Its writes repeat it in their WHERE, as the
	 * wallet writes repeat HELD_WALLET_LINE.
	 */
	String HELD_UTILITY_PAYMENT = "t.status = 'PROCESSING' AND t.responseCode = '" + WalletLegOutcome.IN_PROGRESS_CODE
			+ "' AND t.type = 'UTILITY' AND t.deleted IS NULL ";

	/**
	 * A held single-request transfer (SingleLegOutcome.isHeld) in JPQL. Its writes repeat it in their WHERE, as
	 * the wallet writes repeat HELD_WALLET_LINE. {@code processed} is what tells it from a dispatch in flight.
	 */
	String HELD_SINGLE_LEG = "t.status = 'PROCESSING' AND t.responseCode = '" + WalletLegOutcome.IN_PROGRESS_CODE
			+ "' AND t.type = 'TRANSFER' AND t.extendedType IN ('INTERNAL', 'OWN_ACCOUNT', 'RTGS') "
			+ "AND t.processed IS NOT NULL AND t.deleted IS NULL ";

	/** Any kind of held payment — what the back-office queue lists. */
	String HELD_PAYMENT = "((" + HELD_WALLET_LINE + ") OR (" + HELD_UTILITY_PAYMENT + ") OR (" + HELD_SINGLE_LEG + ")) ";

	/**
	 * Every held payment across all clients — wallet lines, utility payments and single-request transfers —
	 * oldest first: the back-office
	 * queue. Includes what the enquiries never settle (no consent id, past an attempt cap, a claimed bank
	 * credit, a repeated "outcome unknown"): the queue is the one place each of them is settled.
	 */
	@Query(value = "SELECT t FROM Transaction t WHERE " + HELD_PAYMENT + "ORDER BY t.updated ASC",
			countQuery = "SELECT COUNT(t) FROM Transaction t WHERE " + HELD_PAYMENT)
	Page<Transaction> findHeldPayments(Pageable pageable);

	@Query("SELECT COUNT(t) FROM Transaction t WHERE " + HELD_PAYMENT)
	long countHeldPayments();

	/**
	 * Held utility payments due an enquiry, oldest first: dispatched before {@code heldBefore} (the
	 * aggregator may still be saving its own row) and not enquired since {@code updatedBefore}.
	 */
	@Query("SELECT t FROM Transaction t WHERE " + HELD_UTILITY_PAYMENT +
			"AND t.processed < :heldBefore AND t.updated < :updatedBefore " +
			"AND t.reconciliationAttempts < :maxAttempts ORDER BY t.updated ASC")
	List<Transaction> findHeldUtilityPaymentsToEnquire(@Param("heldBefore") LocalDateTime heldBefore,
	                                                   @Param("updatedBefore") LocalDateTime updatedBefore,
	                                                   @Param("maxAttempts") int maxAttempts, Pageable pageable);

	/** Claims a held utility payment for one enquiry, as claimHeldWalletLineForEnquiry claims a wallet line. */
	@Modifying
	@Transactional
	@Query("UPDATE Transaction t SET t.reconciliationAttempts = t.reconciliationAttempts + 1, t.updated = :now " +
			"WHERE t.id = :id AND " + HELD_UTILITY_PAYMENT +
			"AND t.processed < :heldBefore AND t.updated < :updatedBefore AND t.reconciliationAttempts < :maxAttempts")
	int claimHeldUtilityPaymentForEnquiry(@Param("id") String id, @Param("heldBefore") LocalDateTime heldBefore,
	                                      @Param("updatedBefore") LocalDateTime updatedBefore,
	                                      @Param("maxAttempts") int maxAttempts, @Param("now") LocalDateTime now);

	/**
	 * Leaves a held utility payment exactly ONE more enquiry before its cap — after an answer that its outcome
	 * is stored as unknown. Never lowers the count, so it cannot grant a payment more enquiries.
	 */
	@Modifying
	@Transactional
	@Query("UPDATE Transaction t SET t.reconciliationAttempts = :attempts " +
			"WHERE t.id = :id AND " + HELD_UTILITY_PAYMENT + "AND t.reconciliationAttempts < :attempts")
	int raiseHeldUtilityPaymentAttempts(@Param("id") String id, @Param("attempts") int attempts);

	/**
	 * Settles a held utility payment. {@code receipt} is the provider's reference — the caller passes the one
	 * already held when the answer carries none. Never touches {@code debitReference}: on a held payment it is
	 * the debit's reference.
	 */
	@Modifying(clearAutomatically = true)
	@Transactional
	@Query("UPDATE Transaction t SET t.status = :status, t.responseCode = :code, t.responseDescription = :description, " +
			"t.upstreamReference = :receipt, t.notificationStatus = 'NOT_REQUIRED', " +
			"t.processed = :now, t.updated = :now, t.version = COALESCE(t.version, 0) + 1 " +
			"WHERE t.id = :id AND " + HELD_UTILITY_PAYMENT)
	int settleHeldUtilityPayment(@Param("id") String id, @Param("status") TranStatus status,
	                             @Param("code") String code, @Param("description") String description,
	                             @Param("receipt") String receipt, @Param("now") LocalDateTime now);

	/**
	 * Claims a held line for one enquiry: counts the attempt and stamps {@code updated}, which is both what
	 * spaces the enquiries and what makes a second node's claim (same cutoff) miss. Status is untouched, so
	 * the line stays held and a crash after the claim costs one attempt and nothing else.
	 */
	@Modifying
	@Transactional
	@Query("UPDATE Transaction t SET t.reconciliationAttempts = t.reconciliationAttempts + 1, t.updated = :now " +
			"WHERE t.id = :id AND " + HELD_WALLET_LINE + AWAITING_WALLET_ANSWER +
			"AND t.updated < :updatedBefore AND t.reconciliationAttempts < :maxAttempts")
	int claimHeldWalletLineForEnquiry(@Param("id") String id, @Param("updatedBefore") LocalDateTime updatedBefore,
	                                  @Param("maxAttempts") int maxAttempts, @Param("now") LocalDateTime now);

	/**
	 * Settles a held bank-to-wallet line: the wallet credit's verdict is the line's. Never touches
	 * {@code debitReference}: on a bulk child it is the basket debit. Clears the persistence context so the
	 * caller's reload reads this write, not a cached PROCESSING copy.
	 */
	@Modifying(clearAutomatically = true)
	@Transactional
	@Query("UPDATE Transaction t SET t.status = 'COMPLETED', t.responseCode = :code, t.creditResponseCode = :code, " +
			"t.responseDescription = :description, t.creditResponseDescription = :description, " +
			"t.creditReference = :reference, t.upstreamReference = :reference, t.notificationStatus = 'NOT_REQUIRED', " +
			"t.processed = :now, t.updated = :now, t.version = COALESCE(t.version, 0) + 1 " +
			"WHERE t.id = :id AND t.extendedType = 'BANK_TO_WALLET' AND " + BANK_DEBIT_CONFIRMED + "AND " + HELD_WALLET_LINE)
	int settleHeldBankToWallet(@Param("id") String id, @Param("code") String code,
	                           @Param("description") String description, @Param("reference") String reference,
	                           @Param("now") LocalDateTime now);

	/**
	 * Settles a held bank-to-wallet whose BANK DEBIT never happened: nothing moved, no wallet credit is owed and
	 * there is nothing to refund. Lands only while the debit still carries our in-progress mark.
	 */
	@Modifying(clearAutomatically = true)
	@Transactional
	@Query("UPDATE Transaction t SET t.status = 'COMPLETED', t.responseCode = :code, t.debitResponseCode = :code, " +
			"t.responseDescription = :description, t.debitResponseDescription = :description, " +
			"t.notificationStatus = 'NOT_REQUIRED', " +
			"t.processed = :now, t.updated = :now, t.version = COALESCE(t.version, 0) + 1 " +
			"WHERE t.id = :id AND t.extendedType = 'BANK_TO_WALLET' " +
			"AND t.debitResponseCode = '" + WalletLegOutcome.IN_PROGRESS_CODE + "' AND " + HELD_WALLET_LINE)
	int settleHeldBankToWalletDebit(@Param("id") String id, @Param("code") String code,
	                                @Param("description") String description, @Param("now") LocalDateTime now);

	/**
	 * Claims a held bank-to-wallet, whose bank debit is now confirmed, for its wallet credit: records the debit
	 * in place of our in-progress mark. Only the caller that gets 1 sends the credit. The line stays held
	 * (status and response code untouched) — from here it is an ordinary held bank-to-wallet awaiting its wallet
	 * credit, and the credit's answer settles it. It IS on the queue in that state while the credit is in the
	 * air; what keeps anyone from answering "not credited" in that time is the grace period the hand settle
	 * enforces from this write's {@code updated} stamp (service-config.held-decline-grace-seconds).
	 */
	@Modifying(clearAutomatically = true)
	@Transactional
	@Query("UPDATE Transaction t SET t.debitResponseCode = '000', t.debitResponseDescription = :description, " +
			"t.updated = :now, t.version = COALESCE(t.version, 0) + 1 " +
			"WHERE t.id = :id AND t.extendedType = 'BANK_TO_WALLET' " +
			"AND t.debitResponseCode = '" + WalletLegOutcome.IN_PROGRESS_CODE + "' AND " + HELD_WALLET_LINE)
	int claimHeldBankToWalletCredit(@Param("id") String id, @Param("description") String description,
	                                @Param("now") LocalDateTime now);

	/**
	 * Records the wallet platform's "still being processed" for a wallet credit sent after the bank debit was
	 * confirmed by hand: its consent id goes where a dispatch puts it (upstreamReference), which is what the
	 * enquiry asks by. The line stays held.
	 */
	@Modifying(clearAutomatically = true)
	@Transactional
	@Query("UPDATE Transaction t SET t.creditResponseCode = '" + WalletLegOutcome.IN_PROGRESS_CODE + "', " +
			"t.creditResponseDescription = :description, t.creditReference = :consent, t.upstreamReference = :consent, " +
			"t.updated = :now, t.version = COALESCE(t.version, 0) + 1 " +
			"WHERE t.id = :id AND t.extendedType = 'BANK_TO_WALLET' AND t.debitResponseCode = '000' AND " +
			HELD_WALLET_LINE)
	int holdBankToWalletCredit(@Param("id") String id, @Param("consent") String consent,
	                           @Param("description") String description, @Param("now") LocalDateTime now);

	/**
	 * Settles a held single-request transfer (SingleLegOutcome.isHeld) on back office's verdict. The bank's own
	 * reference is not known — its answer never arrived — so upstreamReference is left as it is.
	 */
	@Modifying(clearAutomatically = true)
	@Transactional
	@Query("UPDATE Transaction t SET t.status = 'COMPLETED', t.responseCode = :code, " +
			"t.responseDescription = :description, t.notificationStatus = :notificationStatus, " +
			"t.processed = :now, t.updated = :now, t.version = COALESCE(t.version, 0) + 1 " +
			"WHERE t.id = :id AND " + HELD_SINGLE_LEG)
	int settleHeldSingleLeg(@Param("id") String id, @Param("code") String code,
	                        @Param("description") String description,
	                        @Param("notificationStatus") NotificationStatus notificationStatus,
	                        @Param("now") LocalDateTime now);

	/** Settles a held wallet-to-bank whose wallet debit was declined: nothing moved, no bank credit is owed. */
	@Modifying(clearAutomatically = true)
	@Transactional
	@Query("UPDATE Transaction t SET t.status = 'COMPLETED', t.responseCode = :code, t.debitResponseCode = :code, " +
			"t.responseDescription = :description, t.debitResponseDescription = :description, " +
			"t.debitReference = :reference, t.upstreamReference = :reference, " +
			"t.processed = :now, t.updated = :now, t.version = COALESCE(t.version, 0) + 1 " +
			"WHERE t.id = :id AND t.extendedType = 'WALLET_TO_BANK' AND t.creditResponseCode IS NULL AND " +
			HELD_WALLET_LINE)
	int settleHeldWalletToBankDebit(@Param("id") String id, @Param("code") String code,
	                                @Param("description") String description, @Param("reference") String reference,
	                                @Param("now") LocalDateTime now);

	/**
	 * Claims a held wallet-to-bank, whose wallet debit is now confirmed, for its bank credit: records the
	 * debit and marks the credit in progress. Only the caller that gets 1 sends the credit. The line stays
	 * held (status and response code untouched), so nothing else settles, refunds or re-lists it meanwhile.
	 */
	@Modifying(clearAutomatically = true)
	@Transactional
	@Query("UPDATE Transaction t SET t.debitResponseCode = '000', t.debitResponseDescription = :description, " +
			"t.debitReference = :reference, t.upstreamReference = :reference, " +
			"t.creditResponseCode = '" + WalletLegOutcome.IN_PROGRESS_CODE + "', " +
			"t.creditResponseDescription = '" + WalletLegOutcome.BANK_CREDIT_IN_PROGRESS_DESCRIPTION + "', " +
			"t.updated = :now, t.version = COALESCE(t.version, 0) + 1 " +
			"WHERE t.id = :id AND t.extendedType = 'WALLET_TO_BANK' AND t.creditResponseCode IS NULL AND " +
			HELD_WALLET_LINE)
	int claimHeldWalletToBankCredit(@Param("id") String id, @Param("description") String description,
	                                @Param("reference") String reference, @Param("now") LocalDateTime now);

	/** Settles a held wallet-to-bank whose bank credit was claimed: the credit's outcome is the line's. */
	@Modifying(clearAutomatically = true)
	@Transactional
	@Query("UPDATE Transaction t SET t.status = 'COMPLETED', t.responseCode = :code, t.creditResponseCode = :code, " +
			"t.responseDescription = :description, t.creditResponseDescription = :description, " +
			"t.creditReference = :creditReference, t.upstreamReference = :upstreamReference, " +
			"t.notificationStatus = 'NOT_REQUIRED', " +
			"t.processed = :now, t.updated = :now, t.version = COALESCE(t.version, 0) + 1 " +
			"WHERE t.id = :id AND t.extendedType = 'WALLET_TO_BANK' " +
			"AND t.creditResponseCode = '" + WalletLegOutcome.IN_PROGRESS_CODE + "' AND " + HELD_WALLET_LINE)
	int settleWalletToBankCredit(@Param("id") String id, @Param("code") String code,
	                             @Param("description") String description,
	                             @Param("creditReference") String creditReference,
	                             @Param("upstreamReference") String upstreamReference,
	                             @Param("now") LocalDateTime now);

	@Query(value = """
        SELECT
             a.account_number AS accountNumber,
            a.name AS name,
            u.email AS email,
            u.msisdn AS mobileNumber,
            p.created AS registeredOn,
            COALESCE(CAST(c.last_login AS VARCHAR), 'Has not logged in') AS lastLoginOn,
            COALESCE(
                (SELECT CAST(t.processed AS VARCHAR)
                 FROM transactions t
                 WHERE t.client_id = a.participant_id
                   AND t.status = 'COMPLETED'
                   AND t.deleted IS NULL
                 ORDER BY t.processed DESC
                 LIMIT 1),
                'Has not transacted'
            ) AS lastTransactionOn
        FROM client_accounts a
            JOIN users u ON a.participant_id = u.participant_id
            JOIN credentials c ON u.credential_id = c.id
            JOIN participants p ON a.participant_id = p.id
        WHERE a.account_type = :accountType
          AND a.deleted IS NULL
          AND u.deleted IS NULL
          AND c.deleted IS NULL
          AND p.deleted IS NULL
       """, nativeQuery = true)
	List<OnlineBankingActivity> getOnlineBankingActivity(@Param("accountType") String accountType);

	@Modifying
	@Transactional
	@Query("UPDATE Transaction t " +
			"SET t.status = 'CANCELLED', t.responseCode = '001', t.responseDescription = 'Request cancelled by initiator'" +
			" WHERE t.batchId = :batchId AND (t.status = 'INITIATED' OR t.status = 'PENDING_VERIFICATION')")
	int cancelBatchTransactions(@Param("batchId") String batchId);

	/**
	 * Records on the payment itself that its debit was given back. The reversal job only ever holds a
	 * COPY of the payment — whatever was loaded with its queue page — and must not save that copy,
	 * which could write an old status over a newer one. So the one fact a reversal adds is written on
	 * its own. Until this existed the flag was set on that copy and thrown away, and every payment
	 * whose debit had been returned still read as not reversed. Returns the number of rows marked.
	 */
	@Modifying
	@Transactional
	@Query("UPDATE Transaction t SET t.debitReversed = true WHERE t.id = :id")
	int markDebitReversed(@Param("id") String id);

	/**
	 * Atomically claims an approved batch row for dispatch: flips it to PROCESSING only while it is
	 * still AUTH_APPROVED / BULK_DEBIT_APPROVED. Returns 1 to the single worker that wins the row and
	 * 0 to any other node/cycle that already lost it — so two Hazelcast nodes can't both debit the
	 * same payment, and the loser skips instead of wrongly ERRORing a payable row on a version clash.
	 */
	@Modifying
	@Transactional
	@Query("UPDATE Transaction t SET t.status = 'PROCESSING' " +
			"WHERE t.id = :id AND (t.status = 'AUTH_APPROVED' OR t.status = 'BULK_DEBIT_APPROVED')")
	int claimForProcessing(@Param("id") String id);

	@Modifying
	@Transactional
	@Query("UPDATE Transaction t " +
			"SET t.status = :latestStatus, t.approvedBy = :approvedBy " +
			"WHERE t.batchId = :batchId AND t.status = 'INITIATED'")
	int approveBatchTransactions(@Param("batchId") String batchId, @Param("approvedBy") List<String> approvedBy,
	                             @Param("latestStatus") TranStatus latestStatus);

	@Modifying
	@Transactional
	@Query("UPDATE Transaction t " +
			"SET t.status = :latestStatus, t.debitReference = :debitReference " +
			"WHERE t.batchId = :batchId AND t.status = 'PENDING_BULK_DEBIT'")
	int approveBulkDebitBatchTransactions(@Param("batchId") String batchId,
	                                    @Param("latestStatus") TranStatus latestStatus,
	                             @Param("debitReference") String debitReference);

	@Modifying
	@Transactional
	@Query("UPDATE Transaction t " +
			"SET t.status = 'REJECTED', t.rejectedReason = :rejectedReason, t.rejectedBy = :rejectedBy, " +
			"t.responseDescription = 'Request was rejected', t.responseCode = '001' " +
			"WHERE t.batchId = :batchId AND (t.status = 'INITIATED' OR t.status = 'PENDING_VERIFICATION')")
	int rejectBatchTransactions(@Param("batchId") String batchId, @Param("rejectedBy") List<String>  rejectedBy
			, @Param("rejectedReason") String rejectedReason);

	@Modifying
	@Transactional
	@Query("UPDATE Transaction t " +
			"SET t.status = 'COMPLETED', t.responseCode = :responseCode,  t.responseDescription = :responseDescription " +
			"WHERE t.batchId = :batchId AND t.status = 'PENDING_BULK_DEBIT'")
	int failBulkDebitBatchTransactions(@Param("batchId") String batchId,
	                              @Param("responseCode") String responseCode,
	                              @Param("responseDescription") String responseDescription);


	// Soft-delete filter on the preserved (left) table must sit in WHERE: in a LEFT JOIN an ON-clause
	// predicate on t does not remove t rows, it only affects matching — so t.deleted IS NULL there let
	// soft-deleted transactions through. st.deleted stays in ON so a soft-deleted SAF row still counts
	// as "no match" for the st.id IS NULL anti-join below.
	// Reversal candidates: the debit leg succeeded but the credit leg did NOT. A credit that CRASHED
	// leaves credit_response_code NULL (never set), and in SQL `NULL != '000'` is NULL (not true), so
	// crashed credits were silently excluded and their debited money stranded — hence the explicit
	// IS NULL. A NULL credit code does NOT only mean "crashed": the bank debit is persisted before the
	// wallet credit is sent, so a row mid-dispatch (up to the read timeout) reads debit 000 / credit NULL,
	// and so does a credit we held after getting no answer. Neither may be refunded — the credit may land —
	// and the consumer is what refuses them: a NULL credit code is in no reversal list. A held line (status
	// PROCESSING with the wallet platform's "still being processed" code) is excluded here outright too.
	// Scoped to BANK_TO_WALLET because the reversal executor only reverses that leg today; WALLET_TO_BANK
	// credit-failures need a wallet-side reversal branch.
	@Query(value = "select t.* from transactions as t" +
			" left join saf_transactions as st on t.id = st.original_transaction_id" +
			" and st.deleted is null" +
			" where t.deleted is null" +
			" and t.debit_response_code = '000'" +
			" and (t.credit_response_code is null or t.credit_response_code != '000')" +
			" and t.type = 'TRANSFER'" +
			" and t.extended_type = 'BANK_TO_WALLET'" +
			" and not (t.status = 'PROCESSING' and coalesce(t.response_code, '') = '" + WalletLegOutcome.IN_PROGRESS_CODE + "')" +
			" and t.created >= to_timestamp(:createdAfter, 'YYYY-MM-DD HH24:MI') and st.id is null",
			nativeQuery = true)
	List<Transaction> getFailedTransactions(@Param("createdAfter") String createdAfter);

	@Query(value = """
			SELECT extended_type AS type,
			       currency,
			       SUM(amount) AS totalAmount,
			       COUNT(t.id) AS count,
			       COALESCE(imtt_waiver_reason, 'n/a') AS imttWaiverReason
			FROM transactions AS t
			JOIN participants AS p ON t.client_id = p.id
			WHERE processed >= :startDate
			  AND processed < :endDate
			  AND response_code = '000'
			GROUP BY extended_type, currency, imtt_waiver_reason
			""", nativeQuery = true)
	List<TransactionSummary> getTransactionSummary(@Param("startDate") LocalDateTime startDate,
	                                               @Param("endDate") LocalDateTime endDate);

	Page<Transaction> findAllByTypeAndExtendedTypeAndNotificationStatusIn(
			TranType type,
			ExtendedType extendedType,
			Collection<NotificationStatus> notificationStatuses,
			Pageable pageable);

	Page<Transaction> findAllByTypeAndExtendedTypeAndNotificationStatusInAndProcessedBetween(
			TranType type,
			ExtendedType extendedType,
			Collection<NotificationStatus> notificationStatuses,
			LocalDateTime fromDate,
			LocalDateTime toDate,
			Pageable pageable);

	Page<Transaction> findAllByTypeAndExtendedTypeAndNotificationStatusInAndReferenceContainingIgnoreCase(
			TranType type,
			ExtendedType extendedType,
			Collection<NotificationStatus> notificationStatuses,
			String reference,
			Pageable pageable);

	Page<Transaction> findAllByTypeAndExtendedTypeAndNotificationStatusInAndReferenceContainingIgnoreCaseAndProcessedBetween(
			TranType type,
			ExtendedType extendedType,
			Collection<NotificationStatus> notificationStatuses,
			String reference,
			LocalDateTime fromDate,
			LocalDateTime toDate,
			Pageable pageable);

	@Query("SELECT COUNT(t) FROM Transaction t WHERE t.clientId = :clientId " +
			"AND t.beneficiaryId = :beneficiaryId " +
			"AND t.status NOT IN ('COMPLETED', 'REJECTED', 'CANCELLED', 'ERROR', 'ABORTED', 'EXPIRED', 'BULK_DEBIT_FAILED')")
	long countPendingByBeneficiary(
			@Param("clientId") String clientId,
			@Param("beneficiaryId") String beneficiaryId);

	Page<Transaction> findAllByStandingOrderIdAndClientId(
			String standingOrderId, String clientId, Pageable pageable);

	List<Transaction> findAllByStandingOrderIdAndStatusIn(
			String standingOrderId, List<TranStatus> statuses);

	@Query(" SELECT new zw.co.innbucks.online.banking.domain.dto.StandingOrderExecutionSummary(" +
			"COALESCE(COUNT(t), 0), " +
			"COALESCE(SUM(t.amount), 0), " +
			"COALESCE(SUM(CASE WHEN t.status = 'COMPLETED' AND t.responseCode = '000' " +
			"   THEN 1 ELSE 0 END), 0), " +
			"COALESCE(SUM(CASE WHEN t.status = 'COMPLETED' AND t.responseCode = '000' " +
			"   THEN t.amount ELSE 0 END), 0), " +
			"COALESCE(SUM(CASE WHEN (t.status = 'COMPLETED' OR t.status = 'ERROR' OR " +
			"t.status = 'CANCELLED' OR t.status = 'REJECTED') AND t.responseCode != '000' " +
			"   THEN 1 ELSE 0 END), 0), " +
			"COALESCE(SUM(CASE WHEN (t.status = 'COMPLETED' OR t.status = 'ERROR' OR " +
			"t.status = 'CANCELLED' OR t.status = 'REJECTED') AND t.responseCode != '000' " +
			"   THEN t.amount ELSE 0 END), 0), " +
			"COALESCE(SUM(CASE WHEN t.status = 'INITIATED' OR t.status = 'PENDING_VERIFICATION' " +
			"OR t.status = 'AUTH_APPROVED' " +
			"   THEN 1 ELSE 0 END), 0), " +
			"COALESCE(SUM(CASE WHEN t.status = 'INITIATED' OR t.status = 'PENDING_VERIFICATION' " +
			"OR t.status = 'AUTH_APPROVED' " +
			"   THEN t.amount ELSE 0 END), 0)) " +
			"FROM Transaction t WHERE t.standingOrderId = :standingOrderId " +
			"AND t.clientId = :clientId")
	StandingOrderExecutionSummary getStandingOrderExecutionSummary(
			@Param("clientId") String clientId,
			@Param("standingOrderId") String standingOrderId);

}
