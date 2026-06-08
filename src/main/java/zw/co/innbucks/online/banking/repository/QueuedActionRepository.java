package zw.co.innbucks.online.banking.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;

import java.util.List;
import java.util.Optional;

@Repository
public interface QueuedActionRepository extends JpaCrudRepository<QueuedAction> {

	List<QueuedAction> findAllByCreatedByAndActionAndStatus(String userId, Action action, ActionStatus status);

	// Pessimistic row lock for the approval flow — serialises concurrent approvals of the SAME action
	// so two approvers can't both count as "the Nth approval" and double-advance a tier. No EntityGraph
	// here on purpose: a FOR UPDATE combined with the actionEvents outer join is rejected by some
	// databases; events load lazily once the parent row is locked.
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select qa from QueuedAction qa where qa.id = :id")
	Optional<QueuedAction> lockById(@Param("id") String id);

	@EntityGraph(attributePaths = "actionEvents")
	Optional<QueuedAction> findFirstByIdAndClientId(String id, String clientId);

	@EntityGraph(attributePaths = "actionEvents")
	Optional<QueuedAction> findFirstByResourceIdAndClientId(String resourceId, String clientId);

	void deleteAllByCreatedByAndActionAndStatus(String userId, Action action, ActionStatus status);

}
