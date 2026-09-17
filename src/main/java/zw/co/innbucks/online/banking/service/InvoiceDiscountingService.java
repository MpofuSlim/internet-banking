package zw.co.innbucks.online.banking.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.AttachmentDto;
import zw.co.innbucks.online.banking.domain.dto.DebtorOptionDto;
import zw.co.innbucks.online.banking.domain.dto.FacilityHeadroomDto;
import zw.co.innbucks.online.banking.domain.enums.InvoiceStatus;
import zw.co.innbucks.online.banking.domain.model.Attachment;
import zw.co.innbucks.online.banking.domain.model.Invoice;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface InvoiceDiscountingService extends JpaCrudService<Invoice> {

	ActionResponseDto initiate(Invoice invoice);

	ActionResponseDto initiateApproval(String invoiceId);

	Invoice processClientApproval(ActionApprovalRequest request);

	Invoice cancel(String invoiceId);

	Page<Invoice> getClientInvoices(String clientId, String search, Pageable pageable);

	// --- The debtor's (anchor's) confirmation leg: after the supplier's approvers, before the bank ---

	/** Everything raised against the signed-in debtor, newest first — the "invoices to confirm" list. */
	Page<Invoice> getDebtorInvoices(String debtorParticipantId, String search, Pageable pageable);

	/** How many invoices are waiting on the signed-in debtor's confirmation. */
	long countAwaitingDebtorConfirmation(String debtorParticipantId);

	/** An invoice raised against the signed-in debtor; refuses one that is not. */
	Invoice getDebtorInvoice(String invoiceId);

	/** Opens the debtor user's authorization (token) for the confirmation queued against their company. */
	ActionResponseDto initiateDebtorConfirmation(String invoiceId);

	/** The debtor user's decision — confirm or decline — under the debtor's own approval rules. */
	Invoice processDebtorConfirmation(ActionApprovalRequest request);

	/** The supplier's supporting documents, readable by the debtor asked to confirm the invoice. */
	List<AttachmentDto> getDebtorInvoiceDocuments(String invoiceId);

	/** One of those documents, for download — refused unless it belongs to the debtor's invoice. */
	Attachment getDebtorInvoiceDocument(String invoiceId, String attachmentId);

	/** Everything disbursed inside [from, to), in payout order — the daily register's rows. */
	List<Invoice> getDisbursedBetween(LocalDateTime from, LocalDateTime to);

	/**
	 * The daily disbursement register as CSV: one row per payout in the window (date, supplier, invoice
	 * number, amount applied, charge deducted, amount paid, status), formula-escaped like the export.
	 * An empty window still yields the header row — the email goes out regardless.
	 */
	byte[] disbursementRegisterCsv(List<Invoice> disbursed);

	/**
	 * Back office re-drives a confirmation the debtor's approval rules refused to queue (a TIERED anchor
	 * whose tiers did not cover the amount) once credit has fixed those rules.
	 */
	Invoice resendToDebtor(String invoiceId);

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

	/**
	 * The back-office list. Every filter is optional and they compose; {@code from}/{@code to} are
	 * inclusive calendar days matched against the invoice's creation timestamp.
	 */
	Page<Invoice> getAllInvoices(String search, LocalDate from, LocalDate to, Pageable pageable);

	/** The bank's read of one invoice — empty while it is still with the supplier's own approvers. */
	Optional<Invoice> getForBackOffice(String invoiceId);

	Page<Invoice> getInvoicesByStatus(InvoiceStatus status, String search, LocalDate from, LocalDate to,
			Pageable pageable);

	/**
	 * The back-office list as a CSV file. The date window is REQUIRED and capped by
	 * {@code INVOICE_DISCOUNTING_EXPORT_MAX_RANGE_DAYS} — the export is a windowed extract, never
	 * "the whole table". Reaching the row cap is stated IN the file; a silently truncated extract
	 * reads as the complete story and is worse than a refusal.
	 */
	byte[] exportCsv(InvoiceStatus status, String search, LocalDate from, LocalDate to);

	/** The reviewer's sign-off — a viewer's first look (approve / hold / reject), never an amount. */
	Invoice boReview(String invoiceId);

	Invoice boApprove(String invoiceId);

	Invoice boReject(String invoiceId, String reason);

	Invoice boHold(String invoiceId, String reason);

	Invoice boReleaseHold(String invoiceId);

	/**
	 * Re-queues a failed disbursement. NOT maker-checker: the invoice was already dual-controlled
	 * twice (the client's approvers, then the bank's reviewer and a different approver), and this
	 * re-drives that same authorised payment rather than authorising a new one — so it is a single
	 * operational permission with a mandatory reason and a full audit record.
	 * <p>
	 * {@code verifiedAtBank} is the attestation that no funds moved, and is REQUIRED when the last
	 * attempt's outcome was unknown. That is the double-pay path: BR may already have credited the
	 * supplier, and only a human who has looked at BankersRealm can say otherwise.
	 */
	Invoice retryDisbursement(String invoiceId, String reason, boolean verifiedAtBank);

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
