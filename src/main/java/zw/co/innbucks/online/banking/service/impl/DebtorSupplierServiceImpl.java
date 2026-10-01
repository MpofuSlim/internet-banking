package zw.co.innbucks.online.banking.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.dto.AddDebtorSupplierDto;
import zw.co.innbucks.online.banking.domain.dto.DebtorSupplierDto;
import zw.co.innbucks.online.banking.domain.dto.SupplierCandidateDto;
import zw.co.innbucks.online.banking.domain.dto.SupplierRateSuggestionDto;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.model.DebtorSupplier;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.repository.DebtorSupplierRepository;
import zw.co.innbucks.online.banking.service.DebtorSupplierService;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingFacilityService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class DebtorSupplierServiceImpl implements DebtorSupplierService {

	/** Every audit record about a list entry names it the same way. */
	private static final String AUDIT_RESOURCE_TYPE = "DebtorSupplier";

	private static final String ALREADY_LISTED = "This supplier is already on the debtor's approved list";

	private static final AuditAction ADDED   = AuditAction.INVOICE_DISCOUNTING_ANCHOR_SUPPLIER_ADDED;
	private static final AuditAction REMOVED = AuditAction.INVOICE_DISCOUNTING_ANCHOR_SUPPLIER_REMOVED;

	private final DebtorSupplierRepository repository;
	private final ParticipantService       participantService;
	private final InvoiceDiscountingFacilityService facilityService;
	private final AuditEventPublisher      auditEventPublisher;
	private final InvoiceFacilityNotifier  facilityNotifier;

	@Override
	@Transactional(readOnly = true)
	public List<DebtorSupplierDto> getApprovedSuppliers(String debtorParticipantId) {

		var entries = repository.findAllByDebtorParticipantIdOrderByCreatedAsc(debtorParticipantId);
		// one read for the whole list's supplier flags, rather than one per row
		var facilities = facilityService.findAllByParticipantIdIn(
				entries.stream().map(DebtorSupplier::getSupplierParticipantId).toList());
		return entries.stream()
				.map(entry -> toDto(entry, participantService.get(entry.getSupplierParticipantId()).orElse(null),
						facilities.containsKey(entry.getSupplierParticipantId())
								&& facilities.get(entry.getSupplierParticipantId()).isSupplierEnabled()))
				.toList();
	}

	@Override
	@Transactional(readOnly = true)
	public List<SupplierCandidateDto> getCandidates(String debtorParticipantId) {

		var listed = repository.findAllByDebtorParticipantIdOrderByCreatedAsc(debtorParticipantId).stream()
				.map(DebtorSupplier::getSupplierParticipantId)
				.collect(Collectors.toCollection(HashSet::new));

		// Any active corporate, set up as a supplier or not: the anchor's list is captured FIRST and the
		// supplier's own setup pre-fills from it, so filtering to enabled suppliers would invert the flow.
		return participantService.getParticipantsByType(ParticipantType.CORPORATE).stream()
				.filter(Participant::isActive)
				.filter(candidate -> !Objects.equals(candidate.getId(), debtorParticipantId))
				.filter(candidate -> !listed.contains(candidate.getId()))
				.map(candidate -> SupplierCandidateDto.builder()
						.id(candidate.getId())
						.name(candidate.getName())
						.build())
				.sorted(Comparator.comparing(SupplierCandidateDto::getName,
						Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)))
				.toList();
	}

	@Override
	@SneakyThrows
	public DebtorSupplierDto add(String debtorParticipantId, AddDebtorSupplierDto request) {

		var supplierId = request.getSupplierParticipantId();
		var refusalDetails = Map.<String, Object>of(
				"debtorParticipantId", debtorParticipantId, "supplierParticipantId", supplierId);

		var debtor = requireCorporate(debtorParticipantId, "Debtor", ADDED, refusalDetails);
		var supplier = requireCorporate(supplierId, "Supplier", ADDED, refusalDetails);

		if (Objects.equals(debtor.getId(), supplier.getId())) {
			throw denied(ADDED, "A corporate cannot be its own supplier", refusalDetails);
		}

		if (repository.existsByDebtorParticipantIdAndSupplierParticipantId(debtorParticipantId, supplierId)) {
			throw denied(ADDED, ALREADY_LISTED, refusalDetails);
		}

		var entry = DebtorSupplier.builder()
				.debtorParticipantId(debtorParticipantId)
				.supplierParticipantId(supplierId)
				.suggestedDiscountRate(request.getSuggestedDiscountRate())
				.suggestedFeeRate(request.getSuggestedFeeRate())
				.capturedBy(WebUtil.getUserId())
				.capturedByName(WebUtil.getUserFullName())
				.build();

		DebtorSupplier saved;
		try {
			saved = repository.saveAndFlush(entry);
		} catch (DataIntegrityViolationException e) {
			// The exists-check above is check-then-insert, so two officers can both pass it. The partial
			// unique index is what makes the duplicate impossible; the loser gets the same refusal as
			// the officer who simply arrived second.
			throw denied(ADDED, ALREADY_LISTED, refusalDetails);
		}

		auditEventPublisher.publishSuccess(ADDED, AUDIT_RESOURCE_TYPE, saved.getId(),
				entryDetails(saved, debtor, supplier));

		log.info("User [{}] added supplier [{}] to debtor [{}]'s approved list",
				WebUtil.getUserFullName(), supplierId, debtorParticipantId);

		var supplierEnabled = facilityService.isSupplierEnabled(saved.getSupplierParticipantId());
		facilityNotifier.supplierLinked(saved, debtor, supplier, supplierEnabled);

		return toDto(saved, supplier, supplierEnabled);
	}

	@Override
	@SneakyThrows
	public void remove(String debtorParticipantId, String entryId) {

		// Scoped to the anchor named in the path: an id alone must never take an entry off another
		// debtor's list, however it got into the request.
		var entry = repository.findFirstByIdAndDebtorParticipantId(entryId, debtorParticipantId)
				.orElseThrow(() -> denied(REMOVED, "Approved supplier entry not found",
						Map.of("debtorParticipantId", debtorParticipantId, "entryId", entryId)));

		var debtor = participantService.get(entry.getDebtorParticipantId()).orElse(null);
		var supplier = participantService.get(entry.getSupplierParticipantId()).orElse(null);

		// Audit BEFORE the row leaves the live set, while the names still resolve.
		auditEventPublisher.publishSuccess(REMOVED, AUDIT_RESOURCE_TYPE, entry.getId(),
				entryDetails(entry, debtor, supplier));

		// Soft delete (house pattern): @Where hides the row, the partial unique index ignores it, and the
		// same supplier can be listed again later without colliding with the entry that used to exist.
		entry.setDeleted(LocalDateTime.now());
		repository.saveAndFlush(entry);

		log.info("User [{}] removed supplier [{}] from debtor [{}]'s approved list",
				WebUtil.getUserFullName(), entry.getSupplierParticipantId(), debtorParticipantId);

		// Both names resolve for any live entry; a participant deleted underneath one leaves nobody to tell.
		if (debtor != null && supplier != null) {
			facilityNotifier.supplierUnlinked(debtor, supplier);
		}
	}

	@Override
	@Transactional(readOnly = true)
	public boolean isApprovedSupplier(String debtorParticipantId, String supplierParticipantId) {
		return repository.existsByDebtorParticipantIdAndSupplierParticipantId(
				debtorParticipantId, supplierParticipantId);
	}

	@Override
	@Transactional(readOnly = true)
	public Set<String> getDebtorIdsListing(String supplierParticipantId) {
		return repository.findAllBySupplierParticipantIdOrderByCreatedAsc(supplierParticipantId).stream()
				.map(DebtorSupplier::getDebtorParticipantId)
				.collect(Collectors.toSet());
	}

	@Override
	@Transactional(readOnly = true)
	public List<String> getListingDebtorNames(String supplierParticipantId) {

		return repository.findAllBySupplierParticipantIdOrderByCreatedAsc(supplierParticipantId).stream()
				.map(entry -> participantService.get(entry.getDebtorParticipantId())
						.map(Participant::getName).orElse("Unknown debtor"))
				.toList();
	}

	@Override
	@Transactional(readOnly = true)
	public List<SupplierRateSuggestionDto> getRateSuggestions(String supplierParticipantId) {

		// Only entries that actually carry a rate: an anchor that listed the supplier without pricing
		// them has nothing to suggest, and an empty suggestion on the form would read as "zero".
		return repository.findAllBySupplierParticipantIdOrderByCreatedAsc(supplierParticipantId).stream()
				.filter(entry -> entry.getSuggestedDiscountRate() != null || entry.getSuggestedFeeRate() != null)
				.map(entry -> SupplierRateSuggestionDto.builder()
						.debtorName(participantService.get(entry.getDebtorParticipantId())
								.map(Participant::getName).orElse("Unknown debtor"))
						.suggestedDiscountRate(entry.getSuggestedDiscountRate())
						.suggestedFeeRate(entry.getSuggestedFeeRate())
						.build())
				.toList();
	}

	/**
	 * Either side of an entry must be a live corporate. Invoice discounting is corporate-only on both
	 * sides, and a back-office participant on either would put the bank's own staff profile on a
	 * lending list.
	 */
	private Participant requireCorporate(String participantId, String role, AuditAction action,
	                                     Map<String, Object> details) throws ValidationException {

		var participant = participantService.get(participantId)
				.orElseThrow(() -> denied(action, role + " not found", details));

		if (ParticipantType.CORPORATE != participant.getParticipantType()) {
			throw denied(action, role + " must be a corporate client", details);
		}

		if (!participant.isActive()) {
			throw denied(action, role + " is not active", details);
		}

		return participant;
	}

	/**
	 * Records the refusal, then hands back the exception for the caller to throw. A DENIED is published
	 * immediately rather than on commit, precisely because the rollback is coming.
	 */
	private ValidationException denied(AuditAction action, String reason, Map<String, Object> details) {

		auditEventPublisher.publishDenied(action, reason, details);
		return new ValidationException(reason);
	}

	private Map<String, Object> entryDetails(DebtorSupplier entry, Participant debtor, Participant supplier) {

		var details = new LinkedHashMap<String, Object>();
		details.put("debtorParticipantId", entry.getDebtorParticipantId());
		details.put("debtorName", debtor == null ? "" : debtor.getName());
		details.put("supplierParticipantId", entry.getSupplierParticipantId());
		details.put("supplierName", supplier == null ? "" : supplier.getName());
		details.put("suggestedDiscountRate", entry.getSuggestedDiscountRate());
		details.put("suggestedFeeRate", entry.getSuggestedFeeRate());
		return details;
	}

	private DebtorSupplierDto toDto(DebtorSupplier entry, Participant supplier, boolean supplierEnabled) {

		return DebtorSupplierDto.builder()
				.id(entry.getId())
				.supplierParticipantId(entry.getSupplierParticipantId())
				.supplierName(supplier == null ? "Unknown corporate" : supplier.getName())
				.supplierEnabled(supplier != null && supplierEnabled)
				.suggestedDiscountRate(entry.getSuggestedDiscountRate())
				.suggestedFeeRate(entry.getSuggestedFeeRate())
				.capturedByName(entry.getCapturedByName())
				.created(entry.getCreated())
				.build();
	}
}
