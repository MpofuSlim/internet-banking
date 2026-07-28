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

	/**
	 * Name uniqueness is a CORPORATE rule, so it must only look at corporates. Individuals are people —
	 * duplicate personal names are legitimate and deliberately allowed — and a type-blind lookup would let
	 * an onboarded "John Moyo" block a corporate of the same name, with an error naming a client the
	 * operator cannot even see on the corporates screen.
	 */
	Participant findFirstByNameAndParticipantType(String name, ParticipantType participantType);

	long countAllByParticipantType(ParticipantType participantType);

	List<Participant> findAllByParticipantType(ParticipantType type);

	Page<Participant> findAllByParticipantType(ParticipantType type, Pageable pageable);

	Page<Participant> findAllByParticipantTypeAndNameContainingIgnoreCase(
			ParticipantType type,
			String name,
			Pageable pageable
	);

}
