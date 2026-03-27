package zw.co.innbucks.online.banking.repository;

import org.springframework.data.jpa.repository.EntityGraph;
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

	@EntityGraph(attributePaths = "actionEvents")
	Optional<QueuedAction> findFirstByIdAndClientId(String id, String clientId);

	@EntityGraph(attributePaths = "actionEvents")
	Optional<QueuedAction> findFirstByResourceIdAndClientId(String resourceId, String clientId);

	void deleteAllByCreatedByAndActionAndStatus(String userId, Action action, ActionStatus status);

}
