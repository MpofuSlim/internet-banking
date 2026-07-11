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
import zw.co.innbucks.online.banking.domain.dto.UpdateClientDetailsDto;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.repository.ApprovalTierRepository;
import zw.co.innbucks.online.banking.repository.ParticipantRepository;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class ParticipantServiceImpl extends AbstractJpaCrudService<Participant> implements ParticipantService {

	final ParticipantRepository repository;
	// Repository (not ApprovalTierService) on purpose: the service would close a constructor
	// cycle — ApprovalTierServiceImpl -> UserService -> ParticipantService.
	final ApprovalTierRepository approvalTierRepository;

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
	@SneakyThrows
	public Participant post(Participant participant) {

		// The inherited back office create endpoint would otherwise persist an individual with no user
		// and no permissions (assignUserRole only knows CORPORATE and BACK_OFFICE) — a profile nobody
		// can log into. Individuals must come through onboarding, which creates the user in the same
		// transaction. Fail loud rather than half-create.
		if (ParticipantType.INDIVIDUAL == participant.getParticipantType()) {
			throw new ValidationException("Onboard individuals via the individual onboarding endpoint");
		}

		validate(participant);
		return super.post(participant);
	}

	@Override
	public Participant createIndividual(Participant participant) {

		return super.post(participant);
	}

	@Override
	public boolean isIndividual(String participantId) {

		return repository.findById(participantId)
				.map(participant -> ParticipantType.INDIVIDUAL == participant.getParticipantType())
				.orElse(false);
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

	@Override
	@SneakyThrows
	public Participant updateClientDetails(String clientId, UpdateClientDetailsDto request) {

		Participant participant = getParticipant(clientId);

		List<String> changes = new ArrayList<>();

		// Check and track name change
		if (!Objects.equals(participant.getName(), request.getName())) {
			// Validate name uniqueness (excluding current participant)
			Participant existingByName = enforcesUniqueName(participant.getParticipantType())
					? repository.findFirstByNameAndParticipantType(
							request.getName(), participant.getParticipantType())
					: null;
			if (existingByName != null && !existingByName.getId().equals(clientId)) {
				throw new ValidationException(String.format("Participant with name '%s' already exists",
						request.getName()));
			}

			changes.add(String.format("name: '%s' -> '%s'", participant.getName(), request.getName()));
			participant.setName(request.getName());
		}

		// Check and track email change
		if (!Objects.equals(participant.getEmail(), request.getEmail())) {
			changes.add(String.format("email: '%s' -> '%s'", participant.getEmail(), request.getEmail()));
			participant.setEmail(request.getEmail());
		}

		// Check and track authType change
		if (!Objects.equals(participant.getAuthType(), request.getAuthType())) {
			// An individual profile has exactly one user, so there is never a second approver: any auth
			// type above SIMPLE would leave every action stranded in PENDING_AUTHORIZATION forever.
			// "No authorization" is SIMPLE with the transaction confirmation code switched off, not a
			// different auth type.
			if (ParticipantType.INDIVIDUAL == participant.getParticipantType()
					&& AuthType.SIMPLE != request.getAuthType()) {
				throw new ValidationException("Individual profiles always use simple authorization");
			}

			// TIERED with zero tiers configured rejects every subsequent initiation for the
			// client ("Approval tiers not configured") — a one-click payment outage. Force the
			// safe order: configure tiers first, then enable tiered approval.
			if (AuthType.TIERED == request.getAuthType()
					&& !approvalTierRepository.existsByParticipantId(clientId)) {
				throw new ValidationException(
						"Configure approval levels for this client before enabling tiered approval");
			}
			changes.add(String.format("authType: '%s' -> '%s'", participant.getAuthType(), request.getAuthType()));
			participant.setAuthType(request.getAuthType());
		}

		// Check and track twoFactorAuthEnabled change
		if (participant.isTwoFactorAuthEnabled() != request.getTwoFactorAuthEnabled()) {
			changes.add(String.format("twoFactorAuthEnabled: '%s' -> '%s'",
					participant.isTwoFactorAuthEnabled(), request.getTwoFactorAuthEnabled()));
			participant.setTwoFactorAuthEnabled(request.getTwoFactorAuthEnabled());
		}

		// Check and track rtgsStpEnabled change
		if (request.getRtgsStpEnabled() != null && participant.isRtgsStpEnabled() != request.getRtgsStpEnabled()) {
			changes.add(String.format("rtgsStpEnabled: '%s' -> '%s'",
					participant.isRtgsStpEnabled(), request.getRtgsStpEnabled()));
			participant.setRtgsStpEnabled(request.getRtgsStpEnabled());
		}

		// If no changes were made, throw validation exception
		if (changes.isEmpty()) {
			throw new ValidationException("No changes detected");
		}

		log.info("User [{}] updating participant [{}] with changes: {}",
				WebUtil.getUserFullName(), clientId, String.join(", ", changes));

		return repository.saveAndFlush(participant);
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

		if (!enforcesUniqueName(participant.getParticipantType())) {
			return;
		}

		Participant existingParticipant = repository.findFirstByNameAndParticipantType(
				participant.getName(), participant.getParticipantType());

		if (existingParticipant != null) {
			throw new ValidationException(String.format("Participant with name: %s already exists",
					participant.getName()));
		}
	}

	/**
	 * A participant's name is a company name for corporates — duplicates there signal a mistake. For an
	 * individual it is a person's name, and two "John Moyo"s are both legitimate customers; enforcing
	 * uniqueness would make the second one impossible to onboard. Individual identity rides the username
	 * (unique) and email instead.
	 */
	private boolean enforcesUniqueName(ParticipantType participantType) {

		return ParticipantType.INDIVIDUAL != participantType;
	}
}
