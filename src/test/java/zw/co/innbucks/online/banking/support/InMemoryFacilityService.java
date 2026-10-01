package zw.co.innbucks.online.banking.support;

import zw.co.innbucks.online.banking.domain.model.InvoiceDiscountingFacility;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingFacilityService;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A map-backed {@link InvoiceDiscountingFacilityService} for service tests. Behaves like the real one —
 * no facility means all off, {@code getOrNew} hands back the stored (mutable) facility when there is
 * one — so a test arranges a facility with {@link #of} and asserts on the same instance afterwards.
 */
public class InMemoryFacilityService implements InvoiceDiscountingFacilityService {

	private final Map<String, InvoiceDiscountingFacility> byParticipant = new HashMap<>();
	private final List<InvoiceDiscountingFacility> saved = new ArrayList<>();

	/** The participant's facility, created (all off) and stored on first use. */
	public InvoiceDiscountingFacility of(String participantId) {
		return byParticipant.computeIfAbsent(participantId, InvoiceDiscountingFacility::none);
	}

	/** Every facility passed to {@link #save}, in order. */
	public List<InvoiceDiscountingFacility> saved() {
		return saved;
	}

	@Override
	public InvoiceDiscountingFacility getOrNew(String participantId) {
		var facility = byParticipant.get(participantId);
		return facility != null ? facility : InvoiceDiscountingFacility.none(participantId);
	}

	@Override
	public boolean isSupplierEnabled(String participantId) {
		return getOrNew(participantId).isSupplierEnabled();
	}

	@Override
	public boolean isDebtorEnabled(String participantId) {
		return getOrNew(participantId).isDebtorEnabled();
	}

	@Override
	public Map<String, InvoiceDiscountingFacility> findAllByParticipantIdIn(Collection<String> participantIds) {
		return participantIds.stream().filter(byParticipant::containsKey).distinct()
				.collect(Collectors.toMap(Function.identity(), byParticipant::get));
	}

	@Override
	public InvoiceDiscountingFacility save(InvoiceDiscountingFacility facility) {
		byParticipant.put(facility.getParticipantId(), facility);
		saved.add(facility);
		return facility;
	}
}
