package zw.co.innbucks.online.banking.repository;

import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.DebtorStatus;
import zw.co.innbucks.online.banking.domain.model.Debtor;

import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface DebtorRepository extends JpaCrudRepository<Debtor> {

	List<Debtor> findAllByStatusOrderByNameAsc(DebtorStatus status);

	List<Debtor> findAllByStatusAndParticipantIdNotOrderByNameAsc(DebtorStatus status, String excludedParticipantId);

	List<Debtor> findAllByOrderByNameAsc();

	Optional<Debtor> findByParticipantId(String participantId);

	boolean existsByParticipantId(String participantId);

	List<Debtor> findAllByParticipantIdIn(List<String> participantIds);

	@Query("SELECT d.participantId FROM Debtor d")
	List<String> findAllParticipantIds();
}
