package zw.co.innbucks.online.banking.util;

/**
 * Response codes returned by online-banking services.
 *
 * Two families coexist and MUST NOT be mixed up:
 * <ul>
 *   <li><b>Two-char action codes</b> — approval-workflow outcomes on ActionResponseDto,
 *       BalanceInquiryResponse and entity responseCode fields. The frontend branches on
 *       these via helper.js isSuccessfulResponse / isResponseCode.</li>
 *   <li><b>Three-char transaction codes</b> — the core-banking convention
 *       (TransactionUtil.isSuccessful checks "000"); also stamped on entities while a
 *       resource awaits authorization ("003").</li>
 * </ul>
 */
public final class ResponseCodes {

	private ResponseCodes() {
	}

	// --- two-char action codes ---
	public static final String SUCCESS            = "00";
	public static final String PARTIALLY_APPROVED = "01";
	public static final String REJECTED           = "02";
	public static final String FORBIDDEN          = "03";
	public static final String NOT_FOUND          = "04";
	public static final String INVALID_REQUEST    = "06";
	/** Approval-workflow failures ONLY. A failed TRANSACTION takes {@link #TRAN_PROCESSING_ERROR}. */
	public static final String SYSTEM_ERROR       = "96";

	// --- three-char core-banking transaction codes ---
	public static final String TRAN_SUCCESS               = "000";
	public static final String TRAN_PENDING_AUTHORIZATION = "003";
	/** Same wire value as {@link #TRAN_PENDING_AUTHORIZATION} — the UI treats any "003" as
	 *  submitted-not-settled. Distinct name so back-office-processed flows (telegraphic
	 *  transfers, invoice discounting) read as "approved, awaiting back office" at the call
	 *  site instead of the misleading "pending authorization". */
	public static final String TRAN_PENDING_BACK_OFFICE_PROCESSING = "003";
	public static final String TRAN_INVALID               = "004";
	/** A transaction that DEFINITIVELY failed — ours or an upstream's; both mean the same thing, so the
	 *  two never contradict. NEVER "096": that is zimswitch's code for an outcome it does not yet know
	 *  (money may have moved — {@code resolveZipitStatus} keeps polling on it). Using one string for both
	 *  "it failed" and "we don't know" is how a stranded payment ends up looking settled. */
	public static final String TRAN_PROCESSING_ERROR      = "006";
	/** A status ENQUIRY's answer that the upstream holds no record of the reference asked about — "Unable to
	 *  locate original request". Enquiry answers ONLY: zimswitch-integration and utility-aggregator both send
	 *  it, and a payment either one never recorded never happened. The wallet platform also sends it for a
	 *  consent that has not executed YET, so it is not a verdict there (WalletLegVerdict). */
	public static final String TRAN_ORIGINAL_NOT_FOUND    = "025";
}
