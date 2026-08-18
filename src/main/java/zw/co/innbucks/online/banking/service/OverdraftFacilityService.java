package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.online.banking.domain.dto.OverdraftFacilityDetailsDto;
import zw.co.innbucks.online.banking.domain.model.Invoice;
import zw.co.innbucks.online.banking.domain.model.Participant;

import java.util.Optional;

/**
 * Bridge to bankers-realm-integration's receivable-discounting operations. Both methods
 * ride the existing BankersRealmClient.postTransaction TransactionDto envelope — no
 * dedicated endpoints.
 */
public interface OverdraftFacilityService {

	/**
	 * Creates or updates the supplier's overdraft facility in BR (DrawingPower =
	 * discountingSupplierLimit). BR-first by design: throws with the BR reason on any
	 * failure so the caller persists NOTHING — the local limit and the BR facility can
	 * never drift. Returns the BR LimitID/RefNo the caller must store for future updates.
	 */
	OverdraftFacilityDetailsDto syncSupplierLimit(Participant supplier);

	/**
	 * Runs the BR disbursement chain (application -> sanction -> transfer to the
	 * settlement account) for a BO-approved invoice. Resume state from a previous
	 * attempt (externalReference / loanAccount / externalStatus) is forwarded so BR
	 * skips completed stages. Returns the raw response; callers persist returned ids
	 * via {@link #readDetails} regardless of outcome.
	 */
	TransactionDto disburse(Invoice invoice, Participant supplier);

	/** Extracts the INVOICE_DISCOUNTING_DETAILS payload from a BR response, if present. */
	Optional<OverdraftFacilityDetailsDto> readDetails(TransactionDto response);
}
