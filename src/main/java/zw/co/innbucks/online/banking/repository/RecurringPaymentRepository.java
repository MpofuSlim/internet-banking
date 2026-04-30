package zw.co.innbucks.online.banking.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.RecurringPaymentStatus;
import zw.co.innbucks.online.banking.domain.model.RecurringPayment;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface RecurringPaymentRepository extends JpaCrudRepository<RecurringPayment> {

	List<RecurringPayment> findAllByClientIdOrderByCreatedDesc(String clientId);

	Page<RecurringPayment> findAllByClientId(String clientId, Pageable pageable);

	Optional<RecurringPayment> findFirstByIdAndClientId(String id, String clientId);

	List<RecurringPayment> findAllByStatusInAndNextExecutionDateLessThanEqual(
			List<RecurringPaymentStatus> statuses, LocalDate date);

	@Query("SELECT b FROM RecurringPayment b WHERE b.clientId = :clientId AND (" +
			"LOWER(b.narration) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(b.beneficiaryName) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(b.beneficiaryAccount) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(b.sourceAccount) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\')")
	Page<RecurringPayment> searchClientRecurringPayments(
			@Param("clientId") String clientId,
			@Param("search") String search,
			Pageable pageable);

	@Query("SELECT COUNT(rp) FROM RecurringPayment rp " +
			"WHERE rp.clientId = :clientId " +
			"AND rp.beneficiaryAccount = :accountNumber " +
			"AND rp.status IN ('INITIATED', 'PARTIALLY_APPROVED', 'ACTIVE', 'RETRYING', 'PAUSED')")
	long countActiveSchedulesByBeneficiary(
			@Param("clientId") String clientId,
			@Param("accountNumber") String accountNumber);
}
