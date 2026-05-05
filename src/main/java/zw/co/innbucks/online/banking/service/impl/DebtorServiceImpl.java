package zw.co.innbucks.online.banking.service.impl;

import jakarta.transaction.Transactional;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import zw.co.innbucks.core.exception.ResourceNotFoundException;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.DebtorStatus;
import zw.co.innbucks.online.banking.domain.enums.InvoiceStatus;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.model.Debtor;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.repository.DebtorRepository;
import zw.co.innbucks.online.banking.repository.InvoiceRepository;
import zw.co.innbucks.online.banking.service.DebtorService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.List;

@Slf4j
@Service
@Transactional
public class DebtorServiceImpl extends AbstractJpaCrudService<Debtor> implements DebtorService {

	private static final List<InvoiceStatus> TERMINAL_STATUSES = List.of(
			InvoiceStatus.REJECTED, InvoiceStatus.CANCELLED, InvoiceStatus.COMPLETED, InvoiceStatus.ERROR);

	private final DebtorRepository   repository;
	private final InvoiceRepository  invoiceRepository;
	private final ParticipantService participantService;

	public DebtorServiceImpl(DebtorRepository repository, InvoiceRepository invoiceRepository,
			ParticipantService participantService) {
		this.repository = repository;
		this.invoiceRepository = invoiceRepository;
		this.participantService = participantService;
	}

	@Override
	public JpaCrudRepository<Debtor> getRepository() {
		return repository;
	}

	@Override
	@SneakyThrows
	public Debtor createFromCorporate(String participantId, String notes) {

		if (repository.existsByParticipantId(participantId)) {
			throw new ValidationException("This corporate is already registered as a debtor");
		}

		var participant = participantService.findByIdAndValidate(participantId);

		if (participant.getParticipantType() != ParticipantType.CORPORATE) {
			throw new ValidationException("Only corporate clients can be registered as debtors");
		}

		if (!participant.isActive()) {
			throw new ValidationException("Corporate client must be active to be registered as a debtor");
		}

		var debtor = Debtor.builder()
				.participantId(participantId)
				.name(participant.getName())
				.status(DebtorStatus.ACTIVE)
				.createdByName(WebUtil.getUserFullName())
				.notes(notes)
				.build();

		log.info("Creating debtor from corporate: {} ({})", participant.getName(), participantId);
		return post(debtor);
	}

	@Override
	public List<Debtor> getActiveDebtors() {
		return repository.findAllByStatusOrderByNameAsc(DebtorStatus.ACTIVE);
	}

	@Override
	public List<Debtor> getActiveDebtorsForClient(String currentClientId) {
		return repository.findAllByStatusAndParticipantIdNotOrderByNameAsc(DebtorStatus.ACTIVE, currentClientId);
	}

	@Override
	public List<Debtor> getAllDebtors() {
		return repository.findAllByOrderByNameAsc();
	}

	@Override
	@SneakyThrows
	public Debtor updateDebtor(String debtorId, String notes) {

		var debtor = get(debtorId)
				.orElseThrow(() -> new ResourceNotFoundException("Debtor not found"));

		if (notes != null) debtor.setNotes(notes);

		return put(debtor);
	}

	@Override
	@SneakyThrows
	public Debtor activate(String debtorId) {

		var debtor = get(debtorId)
				.orElseThrow(() -> new ResourceNotFoundException("Debtor not found"));

		if (debtor.getStatus() == DebtorStatus.ACTIVE) {
			throw new ValidationException("Debtor is already active");
		}

		debtor.setStatus(DebtorStatus.ACTIVE);
		log.info("Activating debtor: {} ({})", debtor.getName(), debtorId);
		return put(debtor);
	}

	@Override
	@SneakyThrows
	public Debtor deactivate(String debtorId) {

		var debtor = get(debtorId)
				.orElseThrow(() -> new ResourceNotFoundException("Debtor not found"));

		if (debtor.getStatus() == DebtorStatus.INACTIVE) {
			throw new ValidationException("Debtor is already inactive");
		}

		// prevent deactivation if there are in-flight invoices against this debtor
		long pendingCount = invoiceRepository.countByDebtorIdAndStatusNotIn(debtorId, TERMINAL_STATUSES);
		if (pendingCount > 0) {
			throw new ValidationException(String.format(
					"Cannot deactivate debtor with %d in-flight invoice(s). Resolve or cancel them first", pendingCount));
		}

		debtor.setStatus(DebtorStatus.INACTIVE);
		log.info("Deactivating debtor: {} ({})", debtor.getName(), debtorId);
		return put(debtor);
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
