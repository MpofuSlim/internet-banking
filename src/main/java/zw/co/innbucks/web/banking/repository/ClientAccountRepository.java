package zw.co.innbucks.web.banking.repository;

import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.web.banking.domain.enums.ParticipantType;
import zw.co.innbucks.web.banking.domain.model.ClientAccount;

import java.util.List;
import java.util.Optional;

@Repository
public interface ClientAccountRepository extends JpaCrudRepository<ClientAccount> {

	List<ClientAccount> findAllByParticipantId(String participantId);

	Optional<ClientAccount> findFirstByParticipantIdAndId(String participantId, String accountId);

	long countAllByParticipantId(String participantId);
}
