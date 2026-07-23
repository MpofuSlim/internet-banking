package zw.co.innbucks.online.banking.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import zw.co.innbucks.online.banking.domain.dto.BackOfficeReviewDto;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeReviewStatus;
import zw.co.innbucks.online.banking.domain.enums.ReviewVisibility;
import zw.co.innbucks.online.banking.domain.model.BackOfficeReview;

import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/**
 * Thin orchestrator over BackOfficeReviewService for telegraphic transfers. Owns NO
 * workflow logic — every action delegates to the subsystem (which enforces from-states,
 * role gates and maker-checker), then syncs Transaction.status and sends the TT email.
 */
public interface BackOfficeTelegraphicTransferService {

	Page<BackOfficeReview> findReviews(Collection<BackOfficeReviewStatus> statuses,
			String reference, String participantName,
			LocalDateTime from, LocalDateTime to, Pageable pageable);

	BackOfficeReview reviewFor(String transactionId);

	/**
	 * Maps queue reviews to display rows, enriched with the linked transaction's amount and
	 * destination currency (neither lives on the review) via a single batch fetch.
	 */
	List<BackOfficeReviewDto> toDisplayRows(List<BackOfficeReview> reviews);

	/**
	 * Printable copy of the telegraphic transfer application (PDF) for back-office review —
	 * the same bank-branded form the client can download. Type-guarded to telegraphic transfers.
	 */
	InputStream generateApplicationPdf(String transactionId);

	/** Officer advances the review; the transaction stays AUTH_APPROVED. */
	void process(String transactionId, String comment);

	/**
	 * Supervisor approves (authorises): review APPROVED, transaction stays AUTH_APPROVED (awaiting
	 * settlement), Email #2. The wire is NOT completed here — see {@link #confirmSettlement}.
	 */
	void approve(String transactionId, String comment);

	/**
	 * Officer confirms the wire has been settled off-system: binds the uploaded SWIFT/MT103 proof
	 * (TELEGRAPHIC_TRANSFER_SWIFT, shared with the client), advances the review APPROVED → SETTLED,
	 * marks the transaction COMPLETED and emails the client that the transfer is complete. At least one
	 * SWIFT message document is required.
	 */
	void confirmSettlement(String transactionId, String comment, List<String> swiftMessageSessionIds);

	/** Either role rejects: review REJECTED, transaction REJECTED with reason, Email #3. */
	void reject(String transactionId, String reason);

	/** Parks the review at PENDING_CLIENT_ACTION and sends Email #4. */
	void requestInfo(String transactionId, String message);

	/** Officer records an offline client response; review returns to PENDING_PROCESSING. */
	void resume(String transactionId, String comment);

	/**
	 * Client responds in-app to an information request: binds any uploaded response documents
	 * (TELEGRAPHIC_TRANSFER_RESPONSE), records the reply as a CLIENT action (review returns to PENDING_PROCESSING),
	 * and emails International Banking (Email #5).
	 */
	void respondToInfo(String transactionId, String message, java.util.List<String> attachmentSessionIds);

	void addNote(String transactionId, String note, ReviewVisibility visibility);

	/** Single CSV report of all TT reviews in the window. */
	InputStream generateTelegraphicTransferCsvReport(LocalDateTime from, LocalDateTime to);
}
