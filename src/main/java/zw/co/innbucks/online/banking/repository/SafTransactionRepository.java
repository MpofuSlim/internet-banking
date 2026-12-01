package zw.co.innbucks.online.banking.repository;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.SafType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.SafTransaction;

import java.util.List;

@Repository
public interface SafTransactionRepository extends JpaCrudRepository<SafTransaction> {

	// Bounded: the SAF poller takes one capped page per run instead of loading every matching row
	// into heap at once (volume is unbounded as failed-credit reversals accumulate).
	List<SafTransaction> getAllByStatus(TranStatus status, Pageable pageable);

	/**
	 * Atomically claims a SAF row for reversal: flips {@code from} → {@code to} for exactly one caller.
	 * On a multi-node cluster only the node whose UPDATE matches the still-{@code from} row wins
	 * (returns 1); losers see 0 and skip, so an upstream reversal is posted at most once per poll cycle.
	 * Mirrors {@code TransactionRepository#claimForProcessing} / {@code BatchRepository#claimForBulkDebit}.
	 */
	@Modifying
	@Transactional
	@Query("UPDATE SafTransaction s SET s.status = :to WHERE s.id = :id AND s.status = :from")
	int claimForReversal(@Param("id") String id, @Param("from") TranStatus from, @Param("to") TranStatus to);

	/**
	 * How many rows of one kind a transaction has, whatever became of them. The table's unique constraint
	 * leads with {@code deleted}, which is NULL on every live row — and NULLs never collide — so it does NOT
	 * stop a second row for the same transaction. A caller that must act once per transaction counts first.
	 */
	@Query("SELECT COUNT(s) FROM SafTransaction s WHERE s.transaction.id = :transactionId AND s.type = :type")
	long countByTransactionAndType(@Param("transactionId") String transactionId, @Param("type") SafType type);

}
