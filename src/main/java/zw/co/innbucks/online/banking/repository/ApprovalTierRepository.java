package zw.co.innbucks.online.banking.repository;

import org.springframework.data.jpa.repository.EntityGraph;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.model.ApprovalTier;

import java.util.List;
import java.util.Optional;

public interface ApprovalTierRepository extends JpaCrudRepository<ApprovalTier> {

	// Primary tier-routing query. EntityGraph forces JOIN on members + limits so isEligibleApprover
	// and tier resolution do their membership check in a single query.
	@EntityGraph(attributePaths = {"members", "limits"})
	List<ApprovalTier> findAllByParticipantIdOrderByTierLevelAsc(String participantId);

	@EntityGraph(attributePaths = {"members", "limits"})
	Optional<ApprovalTier> findFirstByParticipantIdAndTierLevel(String participantId, int tierLevel);

	// Lightweight existence probe (no entity hydration). Guards the BASIC/EXTENDED -> TIERED
	// auth-type flip: TIERED with zero levels configured rejects every initiation for the client.
	boolean existsByParticipantId(String participantId);

}
