package zw.co.innbucks.online.banking.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.InvoiceStatus;
import zw.co.innbucks.online.banking.domain.model.Invoice;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public interface InvoiceRepository extends JpaCrudRepository<Invoice> {

	List<Invoice> findAllByClientIdOrderByCreatedDesc(String clientId);

	Optional<Invoice> findFirstByIdAndClientId(String id, String clientId);

	boolean existsByInvoiceNumberAndDebtorIdAndClientId(String invoiceNumber, String debtorId, String clientId);

	@Query("SELECT COALESCE(SUM(i.amount), 0) FROM Invoice i WHERE i.clientId = :clientId " +
			"AND i.status NOT IN :terminalStatuses")
	BigDecimal sumOutstandingAmountByClientId(@Param("clientId") String clientId,
			@Param("terminalStatuses") List<InvoiceStatus> terminalStatuses);

	List<Invoice> findAllByOrderByCreatedDesc();

	List<Invoice> findAllByStatusOrderByCreatedDesc(InvoiceStatus status);

	List<Invoice> findAllByStatusInOrderByCreatedDesc(List<InvoiceStatus> statuses);

	long countByStatus(InvoiceStatus status);

	long countByDebtorIdAndStatusNotIn(String debtorId, List<InvoiceStatus> terminalStatuses);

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
