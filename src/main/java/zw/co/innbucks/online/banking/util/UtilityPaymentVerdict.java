package zw.co.innbucks.online.banking.util;

import org.springframework.util.StringUtils;
import zw.co.innbucks.core.dto.TransactionDto;

/**
 * What utility-aggregator's status enquiry says became of a held utility payment (UtilityPaymentOutcome). The
 * ONE mapping from its answer to what online banking does; read off the OUTER response code only.
 */
public enum UtilityPaymentVerdict {

	/** {@code 000} — the provider has the payment. */
	PAID,
	/** {@code 025} — the aggregator never recorded it, so nothing was debited. Final. */
	NOT_FOUND,
	/**
	 * {@code 096} — the aggregator's own stored "outcome unknown", on a row it will not change. Asking again
	 * once is allowed in case it does; a second answer the same goes to back office.
	 */
	UNRESOLVED,
	/** Any other code — a definitive answer that the payment failed. */
	DECLINED,
	/** {@code 009}, no code, or no answer at all — ask again later. */
	IN_PROGRESS;

	private static final String UNRESOLVED_CODE = "096";

	public static UtilityPaymentVerdict of(TransactionDto response) {
		var code = response == null ? null : response.getResponseCode();
		if (!StringUtils.hasText(code) || WalletLegOutcome.isInProgress(code)) {
			return IN_PROGRESS;
		}
		if (ResponseCodes.TRAN_SUCCESS.equals(code)) {
			return PAID;
		}
		if (ResponseCodes.TRAN_ORIGINAL_NOT_FOUND.equals(code)) {
			return NOT_FOUND;
		}
		if (UNRESOLVED_CODE.equals(code)) {
			return UNRESOLVED;
		}
		return DECLINED;
	}
}
