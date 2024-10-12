package zw.co.innbucks.online.banking.repository;

import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.model.User;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserRepository extends JpaCrudRepository<User> {

	User findFirstByCredential_Username(String username);

	User findFirstByEmail(String email);

	List<User> findAllByParticipantId(String participantId);

	long countAllByParticipantId(String participantId);

	Optional<User> findFirstByParticipantIdAndId(String participant, String userId);

}
