package zw.co.innbucks.online.banking.service.impl;

import jakarta.transaction.Transactional;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import zw.co.innbucks.core.exception.ResourceNotFoundException;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.AnchorStatus;
import zw.co.innbucks.online.banking.domain.enums.InvoiceStatus;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.model.Anchor;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.repository.AnchorRepository;
import zw.co.innbucks.online.banking.repository.InvoiceRepository;
import zw.co.innbucks.online.banking.service.AnchorService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@Service
@Transactional
public class AnchorServiceImpl extends AbstractJpaCrudService<Anchor> implements AnchorService {

	private static final List<InvoiceStatus> TERMINAL_STATUSES = List.of(
			InvoiceStatus.REJECTED, InvoiceStatus.CANCELLED, InvoiceStatus.COMPLETED, InvoiceStatus.ERROR);

	private final AnchorRepository   repository;
	private final InvoiceRepository  invoiceRepository;
	private final ParticipantService participantService;

	public AnchorServiceImpl(AnchorRepository repository, InvoiceRepository invoiceRepository,
			ParticipantService participantService) {
		this.repository = repository;
		this.invoiceRepository = invoiceRepository;
		this.participantService = participantService;
	}

	@Override
	public JpaCrudRepository<Anchor> getRepository() {
		return repository;
	}

	@Override
	@SneakyThrows
	public Anchor createFromCorporate(String participantId, String notes) {

		if (repository.existsByParticipantId(participantId)) {
			throw new ValidationException("This corporate is already registered as an anchor");
		}

		var participant = participantService.findByIdAndValidate(participantId);

		if (participant.getParticipantType() != ParticipantType.CORPORATE) {
			throw new ValidationException("Only corporate clients can be registered as anchors");
		}

		if (!participant.isActive()) {
			throw new ValidationException("Corporate client must be active to be registered as an anchor");
		}

		var anchor = Anchor.builder()
				.participantId(participantId)
				.name(participant.getName())
				.contactEmail(participant.getEmail())
				.status(AnchorStatus.ACTIVE)
				.createdByName(WebUtil.getUserFullName())
				.notes(notes)
				.build();

		log.info("Creating anchor from corporate: {} ({})", participant.getName(), participantId);
		return post(anchor);
	}

	@Override
	public List<Anchor> getActiveAnchors() {
		return repository.findAllByStatusOrderByNameAsc(AnchorStatus.ACTIVE);
	}

	@Override
	public List<Anchor> getAllAnchors() {
		return repository.findAllByOrderByNameAsc();
	}

	@Override
	@SneakyThrows
	public Anchor updateAnchor(String anchorId, String notes, String contactEmail, String contactPhone, String address) {

		var anchor = get(anchorId)
				.orElseThrow(() -> new ResourceNotFoundException("Anchor not found"));

		if (notes != null) anchor.setNotes(notes);
		if (contactEmail != null) anchor.setContactEmail(contactEmail);
		if (contactPhone != null) anchor.setContactPhone(contactPhone);
		if (address != null) anchor.setAddress(address);

		return put(anchor);
	}

	@Override
	@SneakyThrows
	public Anchor activate(String anchorId) {

		var anchor = get(anchorId)
				.orElseThrow(() -> new ResourceNotFoundException("Anchor not found"));

		if (anchor.getStatus() == AnchorStatus.ACTIVE) {
			throw new ValidationException("Anchor is already active");
		}

		anchor.setStatus(AnchorStatus.ACTIVE);
		log.info("Activating anchor: {} ({})", anchor.getName(), anchorId);
		return put(anchor);
	}

	@Override
	@SneakyThrows
	public Anchor deactivate(String anchorId) {

		var anchor = get(anchorId)
				.orElseThrow(() -> new ResourceNotFoundException("Anchor not found"));

		if (anchor.getStatus() == AnchorStatus.INACTIVE) {
			throw new ValidationException("Anchor is already inactive");
		}

		// prevent deactivation if there are in-flight invoices against this anchor
		long pendingCount = invoiceRepository.countByAnchorIdAndStatusNotIn(anchorId, TERMINAL_STATUSES);
		if (pendingCount > 0) {
			throw new ValidationException(String.format(
					"Cannot deactivate anchor with %d in-flight invoice(s). Resolve or cancel them first", pendingCount));
		}

		anchor.setStatus(AnchorStatus.INACTIVE);
		log.info("Deactivating anchor: {} ({})", anchor.getName(), anchorId);
		return put(anchor);
	}

	@Override
	public List<Participant> getAvailableCorporates() {

		var corporates = participantService.getParticipantsByType(ParticipantType.CORPORATE);
		var existingParticipantIds = new java.util.HashSet<>(repository.findAllParticipantIds());

		return corporates.stream()
				.filter(p -> !existingParticipantIds.contains(p.getId()))
				.filter(Participant::isActive)
				.toList();
	}
}
