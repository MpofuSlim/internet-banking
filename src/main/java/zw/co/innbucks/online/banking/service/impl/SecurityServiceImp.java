package zw.co.innbucks.online.banking.service.impl;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.exception.InvalidPasswordResetTokenException;
import zw.co.innbucks.online.banking.domain.model.AuthToken;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.online.banking.domain.model.PasswordResetToken;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.repository.PasswordResetTokenRepository;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.SecurityService;
import zw.co.innbucks.online.banking.service.TokenService;
import zw.co.innbucks.online.banking.util.ResponseCodes;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.time.LocalDateTime;
import java.util.Objects;

@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class SecurityServiceImp implements SecurityService {

	final   UserService                  userService;
	final   TokenService                 tokenService;
	final   ActionService                actionService;
	final   AuthorizationService         authorizationService;
	final   PasswordResetTokenRepository resetTokenRepository;

	@Override
	public PasswordResetToken validatePasswordResetToken(String token) throws InvalidPasswordResetTokenException {

		PasswordResetToken passwordResetToken =
				resetTokenRepository.findFirstByTokenAndExpiryDateIsGreaterThanEqual(token, LocalDateTime.now());

		if (Objects.isNull(passwordResetToken)) {
			throw new InvalidPasswordResetTokenException("Invalid password reset token");
		}

		return passwordResetToken;

	}

	@Override
	public AuthToken initiateMultiFactorAuth(AuthenticatedUser user) {

		var queuedAction = QueuedAction.builder()
				.action(Action.AUTH)
				.status(ActionStatus.PENDING)
				.createdBy(WebUtil.getUserId())
				.clientId(WebUtil.getParticipantId())
				//if we are here, 2fa is enabled for user
				.twoFactorAuthEnabled(true)
				.authType(AuthType.SIMPLE)
				.build();
		var responseDto = authorizationService.initiateAction(queuedAction);

		if ("00".equalsIgnoreCase(responseDto.getResponseCode())) {
			queuedAction.setId(responseDto.getActionId());
		} else {
			//todo failed to initiate action, do something
		}

		var deliveryChannel = Objects.requireNonNull(WebUtil.getCurrentUser()).getPreferedTokenDeliveryChannel();
		return tokenService.generateAndSaveToken(queuedAction, deliveryChannel, 0);
	}

	@Override
	public ActionResponseDto processMultiFactorAuth(ActionApprovalRequest request,
	                                                HttpServletRequest servletRequest) {

		var queuedActionOptional = actionService.get(request.getActionId());

		if (queuedActionOptional.isEmpty()) {
			log.warn(String.format("Failed to locate requested action with id: %s", request.getActionId()));
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.NOT_FOUND)
					.responseDescription("Unable to complete authentication. Please try again or start the process " +
							"over.")
					.build();
		}

		var queuedAction = queuedActionOptional.get();

		var authResponse = authorizationService.authorizeAction(request, queuedAction);

		if ("00".equalsIgnoreCase(authResponse.getResponseCode())) {

			HttpSession session = servletRequest.getSession(false);

			if (!Objects.isNull(session)) {
				session.removeAttribute("multiFactorActionId");
				session.removeAttribute("multiFactorTokenReference");
				session.removeAttribute("tokenDeliveryChannel");
				session.setAttribute("multiFactorAuthenticated", "true");
			}
		}

		return authResponse;
	}

	@Override
	public String changePassword(String token, String password) throws InvalidPasswordResetTokenException,
			ValidationException {

		PasswordResetToken passwordResetToken = validatePasswordResetToken(token);
		userService.changeUserPassword(passwordResetToken.getUserId(), password);
		deleteToken(passwordResetToken.getId());
		return "Request processed successfully";
	}

	@Async
	public void deleteToken(String tokenId) {

		resetTokenRepository.deleteById(tokenId);
	}
}
