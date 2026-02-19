package zw.co.innbucks.online.banking.repository;

import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.AnchorStatus;
import zw.co.innbucks.online.banking.domain.model.Anchor;

import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface AnchorRepository extends JpaCrudRepository<Anchor> {

	List<Anchor> findAllByStatusOrderByNameAsc(AnchorStatus status);

	List<Anchor> findAllByOrderByNameAsc();

	Optional<Anchor> findByParticipantId(String participantId);

	boolean existsByParticipantId(String participantId);

	List<Anchor> findAllByParticipantIdIn(List<String> participantIds);

	@Query("SELECT a.participantId FROM Anchor a")
	List<String> findAllParticipantIds();
}
