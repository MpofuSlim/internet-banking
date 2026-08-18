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
import java.util.List;
import java.util.Optional;

public interface InvoiceRepository extends JpaCrudRepository<Invoice> {

	Optional<Invoice> findFirstByIdAndClientId(String id, String clientId);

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

	Page<Invoice> findAllBy(Pageable pageable);

	Page<Invoice> findAllByStatus(InvoiceStatus status, Pageable pageable);

	Page<Invoice> findAllByClientId(String clientId, Pageable pageable);

	@Query("SELECT i FROM Invoice i WHERE i.clientId = :clientId " +
			"AND (LOWER(i.invoiceNumber) LIKE LOWER(CONCAT('%', :search, '%')) " +
			"OR LOWER(i.debtorName) LIKE LOWER(CONCAT('%', :search, '%')) " +
			"OR LOWER(i.reference) LIKE LOWER(CONCAT('%', :search, '%')))")
	Page<Invoice> searchByClientId(@Param("clientId") String clientId,
			@Param("search") String search, Pageable pageable);

	@Query("SELECT i FROM Invoice i WHERE " +
			"LOWER(i.invoiceNumber) LIKE LOWER(CONCAT('%', :search, '%')) " +
			"OR LOWER(i.debtorName) LIKE LOWER(CONCAT('%', :search, '%')) " +
			"OR LOWER(i.supplierName) LIKE LOWER(CONCAT('%', :search, '%')) " +
			"OR LOWER(i.reference) LIKE LOWER(CONCAT('%', :search, '%'))")
	Page<Invoice> searchAll(@Param("search") String search, Pageable pageable);

	@Query("SELECT i FROM Invoice i WHERE i.status = :status AND (" +
			"LOWER(i.invoiceNumber) LIKE LOWER(CONCAT('%', :search, '%')) " +
			"OR LOWER(i.debtorName) LIKE LOWER(CONCAT('%', :search, '%')) " +
			"OR LOWER(i.supplierName) LIKE LOWER(CONCAT('%', :search, '%')) " +
			"OR LOWER(i.reference) LIKE LOWER(CONCAT('%', :search, '%')))")
	Page<Invoice> searchByStatus(@Param("status") InvoiceStatus status,
			@Param("search") String search, Pageable pageable);
}
