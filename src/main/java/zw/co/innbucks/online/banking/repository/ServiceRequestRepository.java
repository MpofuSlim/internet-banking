package zw.co.innbucks.online.banking.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.ServiceRequest;

import java.util.List;
import java.util.Optional;

public interface ServiceRequestRepository extends JpaCrudRepository<ServiceRequest> {

	// Standalone list — excludes batched children (batchId IS NULL) so a Batch Cash Requests upload
	// doesn't double-list its instructions under /service-requests.
	Page<ServiceRequest> findAllByClientIdAndBatchIdIsNull(String clientId, Pageable pageable);

	@Query("SELECT r FROM ServiceRequest r WHERE r.clientId = :clientId AND r.batchId IS NULL AND (" +
			"LOWER(r.narration) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(r.reference) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\')")
	Page<ServiceRequest> searchByClientIdAndBatchIdIsNull(@Param("clientId") String clientId,
	                                                      @Param("search") String search,
	                                                      Pageable pageable);

	Optional<ServiceRequest> findFirstByIdAndClientId(String requestId, String clientId);

	// --- batched children (a ServiceRequestBatch parent governs these) ---

	// Batch-entry lookup: a single child instruction scoped to its parent batch + client. Used when an
	// approver rejects ONE instruction within a Batch Cash Requests upload (mirror of
	// TransactionRepository.findFirstByIdAndBatchIdAndClientId).
	Optional<ServiceRequest> findFirstByIdAndBatchIdAndClientId(String id, String batchId, String clientId);

	Page<ServiceRequest> findAllByClientIdAndBatchId(String clientId, String batchId, Pageable pageable);

	// Unpaginated child list for the consolidated email + combined PDF (enumerate every instruction).
	List<ServiceRequest> findAllByBatchIdOrderByCreatedAsc(String batchId);

	long countByBatchId(String batchId);

	/**
	 * Bulk-flip every child of a batch to its terminal approved state when the parent batch is fully
	 * approved. Children are never approved individually (they hold no QueuedAction), so they sit in
	 * INITIATED until the batch resolves — mirror of TransactionRepository.approveBatchTransactions.
	 */
	@Modifying
	@Transactional
	@Query("UPDATE ServiceRequest r " +
			"SET r.status = :status, r.approvedBy = :approvedBy, " +
			"r.responseCode = '00', r.responseDescription = 'Request has been approved and submitted for processing' " +
			"WHERE r.batchId = :batchId AND r.status = 'INITIATED'")
	int approveByBatchId(@Param("batchId") String batchId, @Param("approvedBy") List<String> approvedBy,
	                     @Param("status") TranStatus status);

	@Modifying
	@Transactional
	@Query("UPDATE ServiceRequest r " +
			"SET r.status = 'REJECTED', r.rejectedReason = :rejectedReason, r.rejectedBy = :rejectedBy, " +
			"r.responseDescription = 'Request was rejected', r.responseCode = '02' " +
			"WHERE r.batchId = :batchId AND r.status = 'INITIATED'")
	int rejectByBatchId(@Param("batchId") String batchId, @Param("rejectedBy") List<String> rejectedBy,
	                    @Param("rejectedReason") String rejectedReason);

	@Modifying
	@Transactional
	@Query("UPDATE ServiceRequest r " +
			"SET r.status = 'CANCELLED', r.responseCode = '02', " +
			"r.responseDescription = 'Request cancelled by initiator' " +
			"WHERE r.batchId = :batchId AND r.status = 'INITIATED'")
	int cancelByBatchId(@Param("batchId") String batchId);

}
