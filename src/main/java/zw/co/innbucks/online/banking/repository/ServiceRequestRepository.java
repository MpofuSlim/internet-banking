package zw.co.innbucks.online.banking.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.model.ServiceRequest;

import java.util.Optional;

public interface ServiceRequestRepository extends JpaCrudRepository<ServiceRequest> {

	Page<ServiceRequest> findAllByClientId(String clientId, Pageable pageable);

	@Query("SELECT r FROM ServiceRequest r WHERE r.clientId = :clientId AND (" +
			"LOWER(r.narration) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(r.reference) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\')")
	Page<ServiceRequest> searchByClientId(@Param("clientId") String clientId,
	                                      @Param("search") String search,
	                                      Pageable pageable);

	Optional<ServiceRequest> findFirstByIdAndClientId(String requestId, String clientId);

}
