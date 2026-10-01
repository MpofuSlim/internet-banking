package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.online.banking.domain.dto.AddDebtorSupplierDto;
import zw.co.innbucks.online.banking.domain.dto.DebtorSupplierDto;
import zw.co.innbucks.online.banking.domain.dto.SupplierCandidateDto;
import zw.co.innbucks.online.banking.domain.dto.SupplierRateSuggestionDto;

import java.util.List;
import java.util.Set;

/**
 * An anchor's (debtor's) approved supplier list — captured by credit, gating invoice submission.
 *
 * Writes sit behind {@code INVOICE_DISCOUNTING_LIMITS_MANAGE}: the people who size a supplier's facility
 * are the people who decide which anchors it may draw against. No separate permission on purpose.
 */
public interface DebtorSupplierService {

	/** The anchor's list, oldest first, each entry saying whether the supplier is set up yet. */
	List<DebtorSupplierDto> getApprovedSuppliers(String debtorParticipantId);

	/** Corporates credit may still add to this anchor's list — active, not the anchor, not listed. */
	List<SupplierCandidateDto> getCandidates(String debtorParticipantId);

	DebtorSupplierDto add(String debtorParticipantId, AddDebtorSupplierDto request);

	void remove(String debtorParticipantId, String entryId);

	/** The submission gate: does the debtor's list name this supplier? */
	boolean isApprovedSupplier(String debtorParticipantId, String supplierParticipantId);

	/** Every anchor that lists the supplier — narrows the debtor picker on the submission form. */
	Set<String> getDebtorIdsListing(String supplierParticipantId);

	/** The rates each anchor suggested for this supplier — the pre-fill on its setup form. */
	List<SupplierRateSuggestionDto> getRateSuggestions(String supplierParticipantId);

	/** The names of every anchor that lists this corporate — what the supplier's setup tab shows. */
	List<String> getListingDebtorNames(String supplierParticipantId);
}
