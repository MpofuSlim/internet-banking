package zw.co.innbucks.online.banking.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.Batch;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface BatchRepository extends JpaCrudRepository<Batch> {

	List<Batch> findAllByClientIdOrderByUpdatedDesc(String clientId);

	// True if the client still has any batch in a non-terminal state — excludes the terminal set so a
	// new intermediate status is caught automatically. Refuses corporate→individual conversion mid-batch.
	boolean existsByClientIdAndStatusNotIn(String clientId, Collection<TranStatus> statuses);

	Page<Batch> findAllByClientId(String clientId, Pageable pageable);

	Page<Batch> findAllByClientIdAndReferenceContainingIgnoreCase(String clientId, String reference, Pageable pageable);

	// Department-scoped variants — the back office batch list filters by the viewer's department.
	Page<Batch> findAllByClientIdAndGroupId(String clientId, String groupId, Pageable pageable);

	Page<Batch> findAllByClientIdAndGroupIdAndReferenceContainingIgnoreCase(
			String clientId, String groupId, String reference, Pageable pageable);

	List<Batch> findAllByStatusIn(List<TranStatus> status);

	Optional<Batch> findFirstByIdAndClientId(String batchId, String clientId);

	/**
	 * Atomically claims a batch for bulk debit: flips {@code from} → {@code to} for exactly one caller.
	 * The DB row's own lock is the arbiter, so on a multi-node cluster only the node whose UPDATE
	 * matches the still-{@code from} row wins (returns 1); losers see 0 and must skip. Mirrors
	 * {@link TransactionRepository#claimForProcessing} — without it, two nodes polling the same
	 * PENDING_BULK_DEBIT batch within the poll window both post the debit (double money movement).
	 */
	@Modifying
	@Transactional
	@Query("UPDATE Batch b SET b.status = :to WHERE b.id = :id AND b.status = :from")
	int claimForBulkDebit(@Param("id") String id, @Param("from") TranStatus from, @Param("to") TranStatus to);

}
