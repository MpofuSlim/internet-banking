package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.core.dto.trustlink.SwiftMessageDetailDto;
import zw.co.innbucks.core.dto.trustlink.SwiftMessagePageDto;
import zw.co.innbucks.core.exception.ValidationException;

import java.time.LocalDate;

/**
 * The back office's window onto the STP messages (MT103s) exchanged with TrustLink.
 * trustlink-integration owns the messages — this app keeps NO copy, it proxies every read through
 * {@code TrustlinkClient} so the terminal hop stays the single source of truth.
 *
 * Strictly read-only: the portal shows the traffic and cannot touch it. Resend, repair and
 * return-to-source are separate maker-checker features and must never be bolted onto this service.
 *
 * Every method translates an upstream failure into a {@link ValidationException}, which core's
 * DefaultExceptionHandler renders as a plain-text 400 that helper.js {@code getSafeErrorMessage}
 * shows verbatim — a raw Feign exception would reach the user as a stack-trace-shaped 500.
 */
public interface BackOfficeStpMessageService {

	/**
	 * One page of STP messages, newest first (the upstream sorts {@code created DESC} and caps the
	 * page size). Every filter is optional; string filters are case-insensitive contains upstream.
	 */
	SwiftMessagePageDto searchMessages(int page, int size, LocalDate from, LocalDate to, String direction,
	                                   String status, String currency, String reference, String account,
	                                   String bic) throws ValidationException;

	/** The full message, including the raw MT103 text — untrusted content, escape before rendering. */
	SwiftMessageDetailDto getMessage(String id) throws ValidationException;

	/**
	 * The filtered message list as a CSV file — the SAME filters the screen takes, so the file never
	 * claims a scope the operator did not choose. Pages the upstream search until exhausted or the
	 * row ceiling is hit (then the file says so in a trailing comment line), and records the export
	 * on the audit trail before the bytes leave.
	 */
	byte[] exportCsv(LocalDate from, LocalDate to, String direction, String status, String currency,
	                 String reference, String account, String bic) throws ValidationException;
}
