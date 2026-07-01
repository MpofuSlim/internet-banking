package zw.co.innbucks.online.banking.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.model.ServiceRequestBatch;

import java.util.Optional;

public interface ServiceRequestBatchRepository extends JpaCrudRepository<ServiceRequestBatch> {

	Page<ServiceRequestBatch> findAllByClientId(String clientId, Pageable pageable);

	Page<ServiceRequestBatch> findAllByClientIdAndReferenceContainingIgnoreCase(
			String clientId, String reference, Pageable pageable);

	Optional<ServiceRequestBatch> findFirstByIdAndClientId(String batchId, String clientId);

}
