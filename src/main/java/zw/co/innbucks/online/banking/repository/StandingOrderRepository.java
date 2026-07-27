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

	Page<StandingOrder> findAllByClientId(String clientId, Pageable pageable);

	Optional<StandingOrder> findFirstByIdAndClientId(String id, String clientId);

	List<StandingOrder> findAllByStatusInAndNextExecutionDateLessThanEqual(
			List<StandingOrderStatus> statuses, LocalDate date, Pageable pageable);

	/**
	 * Does this client still have a standing order that could fire again?
	 * <p>
	 * Precondition for deleting an individual profile and for converting a corporate into one. Excludes the
	 * terminal states rather than listing the live ones, so a status added later counts as live by default —
	 * the safe direction. A PAUSED order is deliberately LIVE: it is resumable, so the profile is not quiet.
	 * <p>
	 * Called by: {@code IndividualProfileServiceImpl.delete} and {@code ClientConversionServiceImpl.convert}.
	 */
	boolean existsByClientIdAndStatusNotIn(String clientId, List<StandingOrderStatus> statuses);

	@Query("SELECT b FROM StandingOrder b WHERE b.clientId = :clientId AND (" +
			"LOWER(b.narration) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(b.beneficiaryName) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(b.beneficiaryAccount) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(b.beneficiaryBankName) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\')")
	Page<StandingOrder> searchClientStandingOrders(
			@Param("clientId") String clientId,
			@Param("search") String search,
			Pageable pageable);

}
