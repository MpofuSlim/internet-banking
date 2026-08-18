package zw.co.innbucks.online.banking.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.DebtorOptionDto;
import zw.co.innbucks.online.banking.domain.dto.FacilityHeadroomDto;
import zw.co.innbucks.online.banking.domain.dto.InvoiceBoReviewRequest;
import zw.co.innbucks.online.banking.domain.enums.InvoiceStatus;
import zw.co.innbucks.online.banking.domain.model.Invoice;

import java.math.BigDecimal;
import java.util.List;

public interface InvoiceDiscountingService extends JpaCrudService<Invoice> {

	ActionResponseDto initiate(Invoice invoice);

	ActionResponseDto initiateApproval(String invoiceId);

	Invoice processClientApproval(ActionApprovalRequest request);

	Invoice cancel(String invoiceId);

	Page<Invoice> getClientInvoices(String clientId, String search, Pageable pageable);

	/**
	 * The debtor-dropdown options for the CURRENT client — id + name only, and gated the same
	 * way as {@link #initiate}: feature matrix + supplier enablement. Returns the slim DTO
	 * (not Participant) on purpose — the projection is the security boundary; the full
	 * participant carries bank limits and BR identifiers that must not reach a client wire.
	 */
	List<DebtorOptionDto> getDebtorOptions();

	FacilityHeadroomDto getFacilityHeadroom(String clientId);

	BigDecimal getSupplierOutstanding(String clientId);

	BigDecimal getDebtorOutstanding(String debtorParticipantId);

	// --- Back Office ---

	Page<Invoice> getAllInvoices(String search, Pageable pageable);

	Page<Invoice> getInvoicesByStatus(InvoiceStatus status, String search, Pageable pageable);

	Invoice boReview(String invoiceId, InvoiceBoReviewRequest request);

	Invoice boApprove(String invoiceId);

	Invoice boReject(String invoiceId, String reason);

	Invoice boHold(String invoiceId, String reason);

	Invoice boReleaseHold(String invoiceId);

	// --- Disbursement (scheduled job) ---

	/**
	 * Drives the BR disbursement chain for every BANK_APPROVED / SUBMITTED invoice:
	 * SUBMITTED while in flight, then DISBURSED on success or ERROR once
	 * serviceConfig.invoiceDisbursementMaxAttempts is exhausted. Resume ids returned by
	 * BR are persisted after every attempt so retries skip completed BR stages.
	 * Called by: InvoiceDisbursementProcessor (no authenticated user in context).
	 */
	void processPendingDisbursements();
}
