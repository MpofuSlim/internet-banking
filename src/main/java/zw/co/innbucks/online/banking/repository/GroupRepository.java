package zw.co.innbucks.online.banking.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.model.Group;

import java.util.List;
import java.util.Optional;

@Repository
public interface GroupRepository extends JpaCrudRepository<Group> {

	// @Where on Group scopes all of these to non-deleted rows

	List<Group> findAllByParticipantIdAndActiveTrueOrderByNameAsc(String participantId);

	List<Group> findAllByParticipantIdOrderByNameAsc(String participantId);

	Optional<Group> findByIdAndParticipantId(String id, String participantId);

	boolean existsByParticipantIdAndNameIgnoreCase(String participantId, String name);

	@Query("SELECT g FROM Group g WHERE g.participantId = :participantId AND (" +
			"LOWER(g.name) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(g.description) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\')")
	Page<Group> searchGroups(@Param("participantId") String participantId,
	                         @Param("search") String search, Pageable pageable);

	Page<Group> findAllByParticipantId(String participantId, Pageable pageable);
}
