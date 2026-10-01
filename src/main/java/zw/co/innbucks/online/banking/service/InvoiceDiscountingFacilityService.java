package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.online.banking.domain.model.InvoiceDiscountingFacility;

import java.util.Collection;
import java.util.Map;

/**
 * Reads and writes a participant's invoice-discounting facility. A participant with no row has the
 * all-off facility — every read answers for it rather than returning null.
 */
public interface InvoiceDiscountingFacilityService {

	/**
	 * The participant's facility, or an UNSAVED all-off one when it has none. Safe for reads (nothing is
	 * persisted) and for the config save, which persists it on the first change.
	 */
	InvoiceDiscountingFacility getOrNew(String participantId);

	boolean isSupplierEnabled(String participantId);

	boolean isDebtorEnabled(String participantId);

	/** Facilities keyed by participant id; participants with none are absent from the map. */
	Map<String, InvoiceDiscountingFacility> findAllByParticipantIdIn(Collection<String> participantIds);

	InvoiceDiscountingFacility save(InvoiceDiscountingFacility facility);
}
