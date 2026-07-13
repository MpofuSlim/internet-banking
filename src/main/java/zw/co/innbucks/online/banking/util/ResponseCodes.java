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
	public static final String TRAN_PROCESSING_ERROR      = "006";
}
