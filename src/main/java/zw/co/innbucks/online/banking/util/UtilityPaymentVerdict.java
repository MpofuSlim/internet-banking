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
	/** {@code 009}, the retired {@code 004}, no code, or no answer at all — ask again later. */
	IN_PROGRESS;

	public static UtilityPaymentVerdict of(TransactionDto response) {
		var code = response == null ? null : response.getResponseCode();
		// 004 was the aggregator's "no record" before 025 took that meaning. From a build that still sends
		// it, it cannot be told from "not saved yet", so it is no verdict: ask again.
		if (!StringUtils.hasText(code) || WalletLegOutcome.isInProgress(code)
				|| ResponseCodes.TRAN_INVALID.equals(code)) {
			return IN_PROGRESS;
		}
		if (ResponseCodes.TRAN_SUCCESS.equals(code)) {
			return PAID;
		}
		if (ResponseCodes.TRAN_ORIGINAL_NOT_FOUND.equals(code)) {
			return NOT_FOUND;
		}
		if (UtilityPaymentOutcome.UNKNOWN_OUTCOME_CODE.equals(code)) {
			return UNRESOLVED;
		}
		return DECLINED;
	}
}
