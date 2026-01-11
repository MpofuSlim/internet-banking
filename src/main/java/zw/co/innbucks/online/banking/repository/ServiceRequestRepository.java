package zw.co.innbucks.online.banking.repository;

import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.model.ServiceRequest;

import java.util.List;
import java.util.Optional;

public interface ServiceRequestRepository extends JpaCrudRepository<ServiceRequest> {

	List<ServiceRequest> findAllByClientIdOrderByUpdatedDesc(String clientId);

	Optional<ServiceRequest> findFirstByIdAndClientId(String requestId, String clientId);

}
