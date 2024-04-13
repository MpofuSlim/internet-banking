package zw.co.innbucks.web.banking.service;

import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.web.banking.domain.enums.ParticipantType;
import zw.co.innbucks.web.banking.domain.model.Participant;

import java.util.List;
import java.util.Optional;

public interface ParticipantService extends JpaCrudService<Participant> {

	Participant findByIdAndValidate(String participantId) throws ValidationException;

	Optional<Participant> findById(String participantId);

	long countParticipantsByType(ParticipantType participantType);

	long numberOfParticipants();

	Participant changeActiveStatus(String participantId, boolean isActive);

	List<Participant> getParticipants();

	List<Participant> getParticipantsByType(ParticipantType type);
}
