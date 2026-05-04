package zw.co.innbucks.online.banking.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.StandingOrderStatus;
import zw.co.innbucks.online.banking.domain.model.StandingOrder;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface StandingOrderRepository extends JpaCrudRepository<StandingOrder> {

	List<StandingOrder> findAllByClientIdOrderByCreatedDesc(String clientId);

	Page<StandingOrder> findAllByClientId(String clientId, Pageable pageable);

	Optional<StandingOrder> findFirstByIdAndClientId(String id, String clientId);

	List<StandingOrder> findAllByStatusInAndNextExecutionDateLessThanEqual(
			List<StandingOrderStatus> statuses, LocalDate date, Pageable pageable);

	@Query("SELECT b FROM StandingOrder b WHERE b.clientId = :clientId AND (" +
			"LOWER(b.narration) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(b.beneficiaryName) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(b.beneficiaryAccount) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(b.sourceAccount) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\')")
	Page<StandingOrder> searchClientStandingOrders(
			@Param("clientId") String clientId,
			@Param("search") String search,
			Pageable pageable);

}
