package zw.co.innbucks.online.banking.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.enums.NotificationStatus;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.Transaction;

import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.Collection;

public interface BackOfficeRtgsService {

	/**
	 * Check if transaction requires manual review based on participant flag or amount threshold.
	 */
	boolean requiresManualReview(Transaction transaction, Participant participant);

	/**
	 * Get RTGS transactions with optional status, reference and date filters.
	 */
	Page<Transaction> getRtgsTransactions(
			Collection<NotificationStatus> statuses,
			String reference,
			LocalDateTime fromDate,
			LocalDateTime toDate,
			Pageable pageable);

	/**
	 * Approve transaction for Trustlink submission.
	 * Sets notificationStatus to PENDING so next job run picks it up.
	 */
	ActionResponseDto approveForTrustlink(String transactionId, String reviewedBy);

	/**
	 * Reject Trustlink notification.
	 * Sets notificationStatus to REVIEW_REJECTED. Requires reason.
	 */
	ActionResponseDto rejectTrustlinkNotification(String transactionId, String reviewedBy, String reason);

	/**
	 * Generate ZIP report of RTGS transactions, one CSV per currency.
	 */
	InputStream generateRtgsCsvReport(LocalDateTime fromDate, LocalDateTime toDate);
}
