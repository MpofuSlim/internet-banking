package zw.co.innbucks.online.banking.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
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

	Page<Participant> findAllByParticipantType(ParticipantType type, Pageable pageable);

	Page<Participant> findAllByParticipantTypeAndNameContainingIgnoreCase(
			ParticipantType type,
			String name,
			Pageable pageable
	);

}
