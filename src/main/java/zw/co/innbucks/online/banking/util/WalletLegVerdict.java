package zw.co.innbucks.online.banking.util;

import org.springframework.util.StringUtils;
import zw.co.innbucks.core.dto.TransactionDto;

/**
 * What the wallet platform says became of a held wallet leg (see {@link WalletLegOutcome}). Only a
 * definitive answer that provably concerns the leg asked about is a verdict; anything else leaves the
 * line held, because a wrong "failed" refunds or re-sends money that may already have moved.
 */
public enum WalletLegVerdict {

	/** The leg executed: the money moved. */
	PAID,
	/** The leg definitively did not execute: nothing moved. */
	DECLINED,
	/** No usable answer yet — the line stays held. */
	IN_PROGRESS;

	/**
	 * Reads an enquiry response for the consent {@code consentId}. The verdict is the OUTER response code,
	 * read flat as the ZIPIT enquiry reads zimswitch's: {@code 000} paid, {@code 006} declined.
	 *
	 * <p>Either counts only when the response's upstream reference proves it is about THIS consent — the
	 * consent id itself, or the executed transaction id {@code <consentId>.<epoch>}. Bulk lines share one
	 * reference, so an upstream that fell back to looking a leg up by reference could hand back a sibling
	 * line's verdict; an unproven verdict is treated as no verdict. Everything else is IN_PROGRESS,
	 * including {@link ResponseCodes#TRAN_ORIGINAL_NOT_FOUND} (not found): a consent that has not executed yet
	 * may still execute, so here — unlike a ZIPIT or utility enquiry — it is not "never happened".
	 */
	public static WalletLegVerdict of(TransactionDto response, String consentId) {
		if (response == null || !StringUtils.hasText(consentId) || !isAbout(response.getUpstreamReference(), consentId)) {
			return IN_PROGRESS;
		}
		if (ResponseCodes.TRAN_SUCCESS.equals(response.getResponseCode())) {
			return PAID;
		}
		if (ResponseCodes.TRAN_PROCESSING_ERROR.equals(response.getResponseCode())) {
			return DECLINED;
		}
		return IN_PROGRESS;
	}

	private static boolean isAbout(String upstreamReference, String consentId) {
		return upstreamReference != null
				&& (upstreamReference.equals(consentId) || upstreamReference.startsWith(consentId + "."));
	}
}
