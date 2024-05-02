package zw.co.innbucks.web.banking.service;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.web.banking.config.ServiceConfig;
import zw.co.innbucks.web.banking.domain.dto.QueuedActionResponseDto;
import zw.co.innbucks.web.banking.domain.model.QueuedAction;

import java.util.List;

@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class AuthorizationServiceImpl implements AuthorizationService {

	final TokenService        tokenService;
	final ActionService       actionService;
	final ServiceConfig       serviceConfig;
	final NotificationService notificationService;

	@Override
	public QueuedActionResponseDto initiateAction(QueuedAction actionRequest) {

		//validate queued action
		validateQueuedAction(actionRequest);

		//save action
		actionRequest = actionService.post(actionRequest);

		// generate token
		var actionAuthToken = tokenService.generateAndSaveToken(actionRequest, 0);

		// send notification
		notificationService.sendActionNotification();

		//returned queued action response
		return QueuedActionResponseDto.builder()
				.action(actionRequest.getAction())
				.actionId(actionRequest.getId())
				.reference(actionAuthToken.getReference())
				.responseCode("00")
				.responseDescription("Action queued and now pending verification")
				.build();
	}

	@Override
	public QueuedActionResponseDto authorizeAction(QueuedAction actionRequest) {

		return null;
	}

	@SneakyThrows
	private void validateQueuedAction(QueuedAction actionRequest) {

		List<QueuedAction> pendingQueuedActions = actionService.getPendingQueuedActions(actionRequest.getCreatedBy(),
				actionRequest.getAction());

		if (pendingQueuedActions.size() >= serviceConfig.getMaxUserPendingActions()) {
			throw new ValidationException("Too many actions are pending verification for user");
		}
	}
}
