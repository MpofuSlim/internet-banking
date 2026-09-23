package zw.co.innbucks.online.banking.service.impl;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import zw.co.innbucks.online.banking.domain.model.InvoiceDiscountingFacility;
import zw.co.innbucks.online.banking.repository.InvoiceDiscountingFacilityRepository;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingFacilityService;

import java.util.Collection;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Transactional
@RequiredArgsConstructor
public class InvoiceDiscountingFacilityServiceImpl implements InvoiceDiscountingFacilityService {

	private final InvoiceDiscountingFacilityRepository repository;

	@Override
	@Transactional(readOnly = true)
	public InvoiceDiscountingFacility getOrNew(String participantId) {
		return repository.findFirstByParticipantId(participantId)
				.orElseGet(() -> InvoiceDiscountingFacility.none(participantId));
	}

	@Override
	@Transactional(readOnly = true)
	public boolean isSupplierEnabled(String participantId) {
		return participantId != null && repository.existsByParticipantIdAndSupplierEnabledTrue(participantId);
	}

	@Override
	@Transactional(readOnly = true)
	public boolean isDebtorEnabled(String participantId) {
		return participantId != null && repository.existsByParticipantIdAndDebtorEnabledTrue(participantId);
	}

	@Override
	@Transactional(readOnly = true)
	public Map<String, InvoiceDiscountingFacility> findAllByParticipantIdIn(Collection<String> participantIds) {
		if (participantIds == null || participantIds.isEmpty()) {
			return Map.of();
		}
		// (a, b) -> a: the partial unique index makes a second live row impossible, but a merge
		// function keeps a hand-inserted duplicate from turning a list page into a 500
		return repository.findAllByParticipantIdIn(participantIds).stream()
				.collect(Collectors.toMap(InvoiceDiscountingFacility::getParticipantId, Function.identity(),
						(a, b) -> a));
	}

	@Override
	public InvoiceDiscountingFacility save(InvoiceDiscountingFacility facility) {
		return repository.saveAndFlush(facility);
	}
}
