package zw.co.innbucks.web.banking.repository;

import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.web.banking.domain.model.User;

import java.util.List;

@Repository
public interface UserRepository extends JpaCrudRepository<User> {

	User findFirstByCredential_Username(String username);

	User findFirstByEmail(String email);

	List<User> findAllByParticipantId(String participantId);

}
