package zw.co.innbucks.online.banking.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.InvoiceStatus;
import zw.co.innbucks.online.banking.domain.model.Invoice;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface InvoiceRepository extends JpaCrudRepository<Invoice> {

	Optional<Invoice> findFirstByIdAndClientId(String id, String clientId);

	/**
	 * The DEBTOR's view of an invoice raised against it. Scoped to the debtor exactly as
	 * {@link #findFirstByIdAndClientId} is to the supplier, so the anchor's confirmation pages can never
	 * be pointed at somebody else's invoice by id.
	 */
	Optional<Invoice> findFirstByIdAndDebtorParticipantId(String id, String debtorParticipantId);

	/** Everything raised against this debtor — the anchor's "invoices to confirm" list. */
	Page<Invoice> findAllByDebtorParticipantId(String debtorParticipantId, Pageable pageable);

	@Query("SELECT i FROM Invoice i WHERE i.debtorParticipantId = :debtorParticipantId " +
			"AND (LOWER(i.invoiceNumber) LIKE LOWER(CONCAT('%', :search, '%')) " +
			"OR LOWER(i.supplierName) LIKE LOWER(CONCAT('%', :search, '%')) " +
			"OR LOWER(i.reference) LIKE LOWER(CONCAT('%', :search, '%')))")
	Page<Invoice> searchByDebtorParticipantId(@Param("debtorParticipantId") String debtorParticipantId,
			@Param("search") String search, Pageable pageable);

	/** The daily disbursement register: everything paid out inside [from, to), in payout order. */
	List<Invoice> findAllByDisbursedAtGreaterThanEqualAndDisbursedAtLessThanOrderByDisbursedAtAsc(
			LocalDateTime from, LocalDateTime to);

	/** How many invoices wait on this debtor's confirmation — the anchor's nav badge. */
	long countByDebtorParticipantIdAndStatus(String debtorParticipantId, InvoiceStatus status);

	@Query("SELECT (COUNT(i) > 0) FROM Invoice i WHERE i.invoiceNumber = :invoiceNumber " +
			"AND i.debtorParticipantId = :debtorParticipantId AND i.clientId = :clientId " +
			"AND i.status NOT IN :terminalStatuses")
	boolean existsActiveByInvoiceNumberAndDebtorParticipantIdAndClientId(
			@Param("invoiceNumber") String invoiceNumber,
			@Param("debtorParticipantId") String debtorParticipantId,
			@Param("clientId") String clientId,
			@Param("terminalStatuses") List<InvoiceStatus> terminalStatuses);

	@Query("SELECT COALESCE(SUM(i.amount), 0) FROM Invoice i WHERE i.clientId = :clientId " +
			"AND i.status NOT IN :terminalStatuses")
	BigDecimal sumOutstandingAmountByClientId(@Param("clientId") String clientId,
			@Param("terminalStatuses") List<InvoiceStatus> terminalStatuses);

	@Query("SELECT COALESCE(SUM(i.amount), 0) FROM Invoice i WHERE i.debtorParticipantId = :debtorParticipantId " +
			"AND i.status NOT IN :terminalStatuses")
	BigDecimal sumOutstandingAmountByDebtorParticipantId(@Param("debtorParticipantId") String debtorParticipantId,
			@Param("terminalStatuses") List<InvoiceStatus> terminalStatuses);

	long countByStatus(InvoiceStatus status);

	/** Disbursement-job queue: BANK_APPROVED (fresh) + SUBMITTED (retry/resume). */
	List<Invoice> findAllByStatusInOrderByCreatedAsc(List<InvoiceStatus> statuses);

	/**
	 * Atomic, self-committing claim of one invoice for a disbursement attempt. Bumps the attempt
	 * counter and clears the previous attempt's recorded outcome IN THE SAME statement, so once the
	 * remote call goes out the attempt is already on disk — a crash mid-call still counts, and a
	 * blank responseDescription on a SUBMITTED row afterwards is proof the attempt never got an
	 * answer. Returns 0 if the row moved out of a claimable status first (claim lost — skip it).
	 * {@code @Transactional} is load-bearing: the disbursement loop runs with NOT_SUPPORTED, so
	 * this update must open (and commit) its own transaction. Bulk JPQL bypasses the soft-delete
	 * filter, hence the explicit {@code deleted IS NULL}.
	 */
	@Transactional
	@Modifying(clearAutomatically = true)
	@Query("UPDATE Invoice i SET i.status = :claimedStatus, " +
			"i.disbursementAttempts = i.disbursementAttempts + 1, i.responseDescription = NULL " +
			"WHERE i.id = :id AND i.status IN :claimableStatuses AND i.deleted IS NULL")
	int claimForDisbursement(@Param("id") String id,
			@Param("claimedStatus") InvoiceStatus claimedStatus,
			@Param("claimableStatuses") List<InvoiceStatus> claimableStatuses);

	// --- Paginated queries ---

	Page<Invoice> findAllByClientId(String clientId, Pageable pageable);

	@Query("SELECT i FROM Invoice i WHERE i.clientId = :clientId " +
			"AND (LOWER(i.invoiceNumber) LIKE LOWER(CONCAT('%', :search, '%')) " +
			"OR LOWER(i.debtorName) LIKE LOWER(CONCAT('%', :search, '%')) " +
			"OR LOWER(i.reference) LIKE LOWER(CONCAT('%', :search, '%')))")
	Page<Invoice> searchByClientId(@Param("clientId") String clientId,
			@Param("search") String search, Pageable pageable);

	/**
	 * The one back-office list/export query. Every filter is null-tolerant, so status, free text and
	 * the date window compose in any combination instead of multiplying into a branch per shape —
	 * and the CSV the screen downloads is provably the same result set the screen is showing.
	 * <p>
	 * EVERY CAST here is load-bearing, NOT decoration. PostgreSQL cannot type a null bind on its
	 * own: untyped, the search term resolves to bytea ("function lower(bytea) does not exist")
	 * and a bare "param IS NULL" on the dates fails outright ("could not determine data type of
	 * parameter $8"). Either one 500s the list on every load with an empty search box and no
	 * date filter — which is how the screen opens. H2 tolerates the untyped nulls, so no unit
	 * test can catch a cast being tidied away; only the running app on Postgres can.
	 * <p>
	 * The window is half-open on the upper bound: callers pass the START of the day AFTER {@code to},
	 * so an invoice created at 14:30 on the last day of the range is still inside it. A closed
	 * {@code <=} on a date-at-midnight silently drops the final day.
	 */
	@Query("SELECT i FROM Invoice i WHERE " +
			"(:status IS NULL OR i.status = :status) " +
			"AND (:search IS NULL OR " +
			"LOWER(i.invoiceNumber) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%')) " +
			"OR LOWER(i.debtorName) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%')) " +
			"OR LOWER(i.supplierName) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%')) " +
			"OR LOWER(i.reference) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%'))) " +
			"AND (CAST(:from AS LocalDateTime) IS NULL OR i.created >= :from) " +
			"AND (CAST(:to AS LocalDateTime) IS NULL OR i.created < :to)")
	Page<Invoice> searchBackOffice(@Param("status") InvoiceStatus status,
			@Param("search") String search,
			@Param("from") LocalDateTime from,
			@Param("to") LocalDateTime to,
			Pageable pageable);
}
