package zw.co.innbucks.online.banking.service.impl;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.repository.ParticipantRepository;
import zw.co.innbucks.online.banking.service.ParticipantService;

import java.util.List;
import java.util.Optional;

@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class ParticipantServiceImpl extends AbstractJpaCrudService<Participant> implements ParticipantService {

	final ParticipantRepository repository;

	@Override
	public Participant findByIdAndValidate(String participantId) throws ValidationException {

		var participantOptional = get(participantId);

		if (participantOptional.isEmpty()) {
			throw new ValidationException(String.format("Unknown participant id %s", participantId));
		}

		var participant = participantOptional.get();

		if (!participant.isActive()) {
			throw new ValidationException(String.format("Participant with id %s is not active, please contact support",
					participantId));
		}

		return participant;
	}

	@Override
	public long countParticipantsByType(ParticipantType participantType) {

		return repository.countAllByParticipantType(participantType);
	}

	@Override
	public Participant post(Participant participant) {

		validate(participant);
		return super.post(participant);
	}

	@Override
	public JpaCrudRepository<Participant> getRepository() {

		return repository;
	}

	@Override
	public Participant changeActiveStatus(String participantId, boolean isActive) {

		Participant participant = getParticipant(participantId);
		participant.setActive(isActive);

		return repository.saveAndFlush(participant);

	}

	@Override
	public List<Participant> getParticipants() {

		return repository.findAll();
	}

	@Override
	public List<Participant> getParticipantsByType(ParticipantType type) {

		return repository.findAllByParticipantType(type);
	}

	@Override
	public Page<Participant> getParticipantsByType(ParticipantType type, Pageable pageable) {

		return repository.findAllByParticipantType(type, pageable);
	}

	@Override
	public Page<Participant> getParticipantsByTypeAndName(ParticipantType type, String name, Pageable pageable) {

		return repository.findAllByParticipantTypeAndNameContainingIgnoreCase(type, name, pageable);
	}

	private Participant getParticipant(String participantId) {

		Optional<Participant> participantOptional = repository.findById(participantId);

		if (participantOptional.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND,
					String.format("Failed to locate requested resource with id: %s", participantId));
		}

		return participantOptional.get();
	}

	@SneakyThrows
	private void validate(Participant participant) {

		Participant existingParticipant = repository.findFirstByName(participant.getName());

		if (existingParticipant != null) {
			throw new ValidationException(String.format("Participant with name: %s already exists",
					participant.getName()));
		}
	}
}
