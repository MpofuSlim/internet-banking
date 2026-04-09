package zw.co.innbucks.online.banking.repository;

import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;

import java.util.List;
import java.util.Optional;

@Repository
public interface ClientAccountRepository extends JpaCrudRepository<ClientAccount> {

	List<ClientAccount> findAllByParticipantId(String participantId);

	List<ClientAccount> findAllByParticipantIdAndReadOnlyAccountIs(String participantId, boolean readOnly);

	Optional<ClientAccount> findFirstByParticipantIdAndId(String participantId, String accountId);

	Optional<ClientAccount> findFirstByParticipantIdAndAccountNumber(String participantId, String accountNumber);

	long countAllByParticipantId(String participantId);

	boolean existsByParticipantIdAndReadOnlyAccountIsTrue(String participantId);

	List<ClientAccount> findAllByParticipantIdAndZimraTaxAccountTrue(String participantId);
}
