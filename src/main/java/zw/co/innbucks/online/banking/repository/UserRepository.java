package zw.co.innbucks.online.banking.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.User;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserRepository extends JpaCrudRepository<User> {

	User findFirstByCredential_Username(String username);

	User findFirstByEmail(String email);

	List<User> findAllByParticipantId(String participantId);

	Page<User> findAllByParticipantId(String participantId, Pageable pageable);

	@Query("SELECT u FROM User u JOIN u.permissions p WHERE u.participantId = :participantId AND p.name = :permission")
	List<User> findUsersByParticipantIdAndPermission(@Param("participantId") String participantId,
	                                                 @Param("permission") SystemPermission permission);

	@Query("SELECT u FROM User u WHERE u.participantId = :participantId AND (" +
			"LOWER(u.firstName) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(u.lastName) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(u.email) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(u.msisdn) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\')")
	Page<User> searchClientUsers(@Param("participantId") String participantId,
	                             @Param("search") String search,
	                             Pageable pageable);

	long countAllByParticipantId(String participantId);

	Optional<User> findFirstByParticipantIdAndId(String participant, String userId);

}
