package zw.co.innbucks.online.banking.repository;

import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.model.Participant;

import java.util.List;

@Repository
public interface ParticipantRepository extends JpaCrudRepository<Participant> {

	Participant findFirstByName(String name);

	long countAllByParticipantType(ParticipantType participantType);

	List<Participant> findAllByParticipantType(ParticipantType type);

}
