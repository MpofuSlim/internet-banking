package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.core.dto.auth.ActionTokenRequestDto;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.ZimraRegistrationCaptureDto;
import zw.co.innbucks.online.banking.domain.dto.ZimraTaxpayerDto;
import zw.co.innbucks.online.banking.domain.model.ZimraRegistrationRequest;

/**
 * A corporate nominating its own ZIMRA TIN and the accounts that may pay its domestic tax.
 *
 * <p>Self-service on the standard approval engine: the capture is queued as {@code Action.ZIMRA_REGISTRATION},
 * forced to SIMPLE, and confirmed by its initiator alone (with the participant's OTP when 2FA is on). The
 * ZIMRA SIGN_UP is sent from the confirmation, never at capture, and only a {@code 000} answer changes the
 * participant's TIN or any account's flag — each save replaces the whole registered set.
 */
public interface ZimraRegistrationService extends JpaCrudService<ZimraRegistrationRequest> {

	/** Verifies any TIN with ZIMRA server-side; the browser never supplies a taxpayer name or "verified" flag. */
	ZimraTaxpayerDto verifyTin(String tin);

	/**
	 * Captures the registration for the ACTIVE participant, queues it and opens the initiator's confirmation.
	 * The returned response carries {@code actionId}, {@code reference} and {@code twoFactorAuthEnabled}:
	 * with 2FA off the browser completes it straight away with a null token.
	 */
	ActionResponseDto initiate(ZimraRegistrationCaptureDto capture);

	/** The initiator's confirmation. This is where SIGN_UP is sent and the local records follow ZIMRA's answer. */
	ZimraRegistrationRequest processApproval(ActionApprovalRequest request);

	/** The initiator withdrawing a request that is still awaiting confirmation. */
	ZimraRegistrationRequest cancel(String requestId);

	/** Re-sends the confirmation code, on the initiator's own request only. */
	ActionResponseDto resendToken(ActionTokenRequestDto request, boolean useAlternativeDeliveryChannel);
}
