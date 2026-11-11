package zw.co.innbucks.online.banking.service.impl;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Async;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.rest.client.MessengerClient;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.enums.TokenDeliveryChannel;
import zw.co.innbucks.online.banking.domain.model.AuthToken;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.repository.TokenRepository;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.TokenService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Objects;

import static zw.co.innbucks.core.util.Util.getRandomNumber;
import static zw.co.innbucks.core.util.Util.getRandomText;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getAuthEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getAuthSmsNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getOtpEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.otpActionLabel;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getOtpSmsNotification;
import static zw.co.innbucks.online.banking.util.WebUtil.getDisplayText;

@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class TokenServiceImpl implements TokenService {

	final ServiceConfig         serviceConfig;
	final TokenRepository       tokenRepository;
	final NotificationService   notificationService;
	final MessengerClient       messengerClient;
	final BCryptPasswordEncoder bCryptPasswordEncoder;
	final Environment           environment;
	final AuditEventPublisher   auditEventPublisher;
	public static final String                INVALID_TOKEN_ERROR = "The token is invalid or expired, please try again.";
	private static final String               RESOURCE_TYPE       = "QueuedAction";

	@Override
	public void deleteExpiredToken(LocalDateTime asAtDateTime) {

		tokenRepository.deleteTokenByExpiryDateBefore(asAtDateTime);
	}

	@Async
	@Override
	public void invalidateToken(AuthToken deviceAuthToken) {

		tokenRepository.deleteById(deviceAuthToken.getId());
	}

	@Override
	public AuthToken generateAndSaveToken(QueuedAction queuedAction, TokenDeliveryChannel deliveryChannel,
	                                      int resendAttempts) {

		var authToken = AuthToken.builder()
				.actionId(queuedAction.getId())
				.userId(WebUtil.getUserId())
				.reference(getRandomText(6))
				.expiryDate(LocalDateTime.now().plusMinutes(serviceConfig.getDefaultTokenExpiry()))
				.resendAttempts(resendAttempts)
				.deliveryChannel(deliveryChannel)
				.build();

		if (queuedAction.isTwoFactorAuthEnabled()) {
			String clearToken = getRandomNumber(6);
			authToken.setToken(bCryptPasswordEncoder.encode(clearToken));

			// SECURITY: Only log token metadata in non-production environments
			boolean isProdProfile = Arrays.asList(environment.getActiveProfiles()).contains("prod");
			if (serviceConfig.isLogClearToken() && !isProdProfile) {
				// Dev/UAT only: logs the clear token so Playwright/manual QA can complete 2FA without a
				// real inbox. Double-gated by the logClearToken flag AND a non-prod profile, so it can
				// never fire in production. Keep the flag OFF outside dev.
				log.info("[QA] Token generated: actionId [{}], action [{}], reference [{}], deliveryChannel [{}], clearToken [{}]",
						queuedAction.getId(), queuedAction.getAction().toString(),
						authToken.getReference(), deliveryChannel, clearToken);
			}

			switch (queuedAction.getAction()) {
				// Every value-bearing/approvable Action whose OTP body is the generic "authorize your X"
				// template must be listed here, or a 2FA-enabled participant gets a bcrypt-saved token
				// that is never delivered — the order/request is then unapprovable in prod. STANDING_ORDER,
				// ADD_CLIENT_ACCOUNT, REMOVE_CLIENT_ACCOUNT and INVOICE_DISCOUNTING were missing (same bug
				// class previously fixed for SERVICE_REQUEST_BATCH). getDisplayText humanises the Action
				// for the subject/body.
				case TRANSACTION, BATCH_PAYMENT, ADD_BENEFICIARY, SERVICE_REQUEST, SERVICE_REQUEST_BATCH,
						STANDING_ORDER, ADD_CLIENT_ACCOUNT, REMOVE_CLIENT_ACCOUNT, STP_MESSAGE_RESUBMIT,
						STP_MESSAGE_REPAIR, STP_MESSAGE_REPROCESS, INVOICE_DISCOUNTING,
						INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION, CLIENT_ONBOARDING, CLIENT_MAINTENANCE,
						ZIMRA_REGISTRATION, BANK_TAX_PAYMENT -> {
					switch (deliveryChannel) {
						case EMAIL -> {
							var notificationContent = getOtpEmailNotification(queuedAction.getAction(), clearToken,
									authToken.getReference());
							var subject = String.format("%s Authorization for Your Online Banking | %s [%s]",
									otpActionLabel(queuedAction.getAction()),
									WebUtil.getParticipantName(), StringUtils.substring(queuedAction.getId(), 0, 4));
							notificationService.sendEmail(new String[]{Objects.requireNonNull(WebUtil.getCurrentUser()).getEmail()}, subject,
									notificationContent, true);
						}
						case SMS -> {
							if (Objects.nonNull(WebUtil.getCurrentUser()) && Objects.nonNull(WebUtil.getCurrentUser().getMsisdn())) {
								var notification = getOtpSmsNotification(queuedAction.getAction(), clearToken,
										authToken.getReference(),
										Objects.requireNonNull(WebUtil.getCurrentUser()).getMsisdn());
								messengerClient.sendNotification(notification);
							} else {
								log.warn("Msisdn for {} is not configured and token will not be send",
										WebUtil.getCurrentUser().getFullName());
							}

						}
					}
				}
				case AUTH -> {
					switch (deliveryChannel) {
						case EMAIL -> {
							var notificationContent = getAuthEmailNotification(clearToken, authToken.getReference());
							var subject = String.format("Secure Check-In to Online Banking | %s [%s]",
									WebUtil.getParticipantName(), StringUtils.substring(queuedAction.getId(), 0, 4));
							notificationService.sendEmail(new String[]{Objects.requireNonNull(WebUtil.getCurrentUser()).getEmail()}, subject,
									notificationContent, true);
						}
						case SMS -> {
							if (Objects.nonNull(WebUtil.getCurrentUser()) && Objects.nonNull(WebUtil.getCurrentUser().getMsisdn())) {
								var notification = getAuthSmsNotification(clearToken, authToken.getReference(),
										WebUtil.getCurrentUser().getMsisdn());
								messengerClient.sendNotification(notification);
							} else {
								log.warn("Msisdn for {} is not configured and token will not be send",
										WebUtil.getCurrentUser().getFullName());
							}

						}
					}
				}
			// Fail loud, not silent: a new Action reaching 2FA with no delivery arm above would
			// otherwise save a token nobody receives. Log an error so it surfaces instead of
			// silently stranding the approval (the exact bug this task fixed for standing orders).
			default -> log.error("2FA token generated but no delivery arm wired for action [{}] — "
					+ "token saved but NOT sent (actionId [{}])", queuedAction.getAction(), queuedAction.getId());
			}

			// One place covers both flavours of 2FA: Action.AUTH is the login step-up, everything else is
			// an approval step-up. The clear token is NEVER recorded — only that one was asked for.
			var event = AuditEvent.builder()
					.action(AuditAction.MFA_REQUESTED)
					.result(AuditResult.SUCCESS)
					.resourceType(RESOURCE_TYPE)
					.resourceId(queuedAction.getId())
					.build();
			event.with("deliveryChannel", deliveryChannel);
			event.with("queuedAction", queuedAction.getAction());
			auditEventPublisher.publish(event);
		}

		return tokenRepository.saveAndFlush(authToken);
	}

	@SneakyThrows
	@Override
	public void verifyAndValidateActionToken(ActionApprovalRequest request) {

		AuthToken actionAuthToken = null;

		try {
			actionAuthToken = getAndValidateToken(request.getActionId(), WebUtil.getUserId(),
					request.getReference());

			incrementAttempts(actionAuthToken);
			validateToken(actionAuthToken, "Action", request.getReference());

			boolean tokenMatches = bCryptPasswordEncoder.matches(request.getToken(), actionAuthToken.getToken());

			if (!tokenMatches) {
				log.warn("Received invalid actionToken for reference {}", request.getReference());
				throw new ValidationException(INVALID_TOKEN_ERROR);
			}

			invalidateToken(actionAuthToken);

			auditEventPublisher.publishSuccess(AuditAction.MFA_VALIDATED, RESOURCE_TYPE, request.getActionId(),
					null);

		} catch (Exception e) {
			// Every way this can fail — unknown token, expired, too many attempts, wrong code — is one
			// audited MFA_FAILED, then the original exception continues on its way untouched. Published
			// as a FAILURE so it is written immediately: the throw is about to roll this transaction
			// back, and an after-commit record would never be written at all.
			var event = AuditEvent.builder()
					.action(AuditAction.MFA_FAILED)
					.result(AuditResult.FAILURE)
					.resourceType(RESOURCE_TYPE)
					.resourceId(request.getActionId())
					.failureReason(e.getMessage())
					.build();
			if (Objects.nonNull(actionAuthToken)) {
				event.with("attemptCount", actionAuthToken.getVerifyAttempts());
			}
			auditEventPublisher.publish(event);

			throw e;
		}
	}

	@Override
	@SneakyThrows
	public AuthToken getAndValidateToken(String actionId, String reference) {

		AuthToken authToken = tokenRepository.findFirstByActionIdAndReference(actionId, reference);

		if (Objects.isNull(authToken)) {
			log.warn("Failed to locate requested token for actionId: {} with reference: {}", actionId, reference);
			throw new ValidationException(INVALID_TOKEN_ERROR);
		}

		return authToken;
	}

	@SneakyThrows
	private AuthToken getAndValidateToken(String actionId, String userid, String reference) {

		var authTokenOptional = tokenRepository.findFirstByActionIdAndUserIdAndReference(actionId, userid, reference);

		if (authTokenOptional.isEmpty()) {
			log.warn("Failed to locate requested token for actionId: {} with reference {}", actionId, reference);
			throw new ValidationException(INVALID_TOKEN_ERROR);
		}

		return authTokenOptional.get();

	}

	@SneakyThrows
	private void validateToken(AuthToken authToken, String type, String reference) {

		if (authToken.getVerifyAttempts() >= serviceConfig.getMaxTokenVerificationAttempts()) {
			log.warn("Received {} token validation with reference {} but max verification attempts {} reached", type,
					reference, serviceConfig.getMaxTokenVerificationAttempts());
			throw new ValidationException(INVALID_TOKEN_ERROR);
		}

		if (LocalDateTime.now().isAfter(authToken.getExpiryDate())) {
			log.warn("Received {} token validation for expired token reference {}", type, reference);
			throw new ValidationException(INVALID_TOKEN_ERROR);
		}
	}

	private void incrementAttempts(AuthToken authToken) {

		authToken.setVerifyAttempts(authToken.getVerifyAttempts() + 1);
		tokenRepository.saveAndFlush(authToken);
	}
}
