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

	List<Transaction> findAllByClientIdAndBatchIdAndResponseCodeNotOrderByCreatedDesc(String clientId, String batchId,
	                                                                            String responseCodeNot);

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
	 * poller. Returns the number settled; the caller logs each one, because every one is a write that
	 * should not have been lost.
	 */
	@Modifying
	@Transactional
	@Query("UPDATE Transaction t SET t.status = 'COMPLETED' " +
			"WHERE t.batchId = :batchId AND t.status = 'PROCESSING' AND t.extendedType <> 'ZIPIT' " +
			"AND COALESCE(t.responseCode, '') <> '' AND t.processed IS NOT NULL")
	int settleAnsweredProcessingChildren(@Param("batchId") String batchId);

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
	// IS NULL. Processing is synchronous and persists once, so a NULL credit code here means "crashed",
	// not "in flight". Scoped to BANK_TO_WALLET because the reversal executor only reverses that leg
	// today; WALLET_TO_BANK credit-failures need a wallet-side reversal branch (see P2-E follow-up).
	@Query(value = "select t.* from transactions as t" +
			" left join saf_transactions as st on t.id = st.original_transaction_id" +
			" and st.deleted is null" +
			" where t.deleted is null" +
			" and t.debit_response_code = '000'" +
			" and (t.credit_response_code is null or t.credit_response_code != '000')" +
			" and t.type = 'TRANSFER'" +
			" and t.extended_type = 'BANK_TO_WALLET'" +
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
