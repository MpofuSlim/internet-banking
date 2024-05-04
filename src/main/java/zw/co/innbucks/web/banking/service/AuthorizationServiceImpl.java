package zw.co.innbucks.web.banking.service;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.web.banking.config.ServiceConfig;
import zw.co.innbucks.web.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.web.banking.domain.dto.QueuedActionResponseDto;
import zw.co.innbucks.web.banking.domain.enums.ActionStatus;
import zw.co.innbucks.web.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.web.banking.domain.model.QueuedAction;
import zw.co.innbucks.web.banking.domain.model.QueuedActionEvent;
import zw.co.innbucks.web.banking.util.WebUtil;

import java.util.List;

import static zw.co.innbucks.web.banking.domain.enums.SystemPermission.ROLE_BACK_OFFICE_SUPERVISOR;
import static zw.co.innbucks.web.banking.domain.enums.SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION;

@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class AuthorizationServiceImpl implements AuthorizationService {

	final TokenService        tokenService;
	final ActionService       actionService;
	final ServiceConfig       serviceConfig;
	final ParticipantService  participantService;
	final NotificationService notificationService;

	@Override
	public QueuedActionResponseDto initiateAction(QueuedAction actionRequest) {

		//validate queued action
		validateQueuedAction(actionRequest);

		var participantOptional = participantService.findById(actionRequest.getClientId());

		if (participantOptional.isEmpty()) {
			return QueuedActionResponseDto.builder()
					.responseCode("06")
					.responseCode("Invalid client id provided")
					.build();
		}

		/* this is needed in case the client auth type changes,
		/ the action can still proceed with the auth flow as when it was created or possible cancelled
		 */
		actionRequest.setAuthType(participantOptional.get().getAuthType());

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
	public QueuedActionResponseDto authorizeAction(ActionApprovalRequest request) {

		//verify queued action exist
		var queuedActionOptional = actionService.get(request.getActionId());

		if (queuedActionOptional.isEmpty()) {
			return QueuedActionResponseDto.builder()
					.responseCode("04")
					.responseCode(String.format("Failed to locate requested action with id: %s",
							request.getActionId()))
					.build();
		}

		var queuedAction = queuedActionOptional.get();

		//validate if queued action is still valid
		if (queuedAction.getStatus() != ActionStatus.PENDING &&
				queuedAction.getStatus() != ActionStatus.PARTIALLY_APPROVED) {
			return QueuedActionResponseDto.builder()
					.responseCode("06")
					.responseCode(String.format("Operation not allowed, requested is already: %s",
							queuedAction.getStatus()))
					.build();
		}

		//check whether user has permissions to action
		switch (queuedAction.getAction()) {
			case TRANSACTION -> {
				if (!WebUtil.hasPermission(String.valueOf(ROLE_CLIENT_APPROVE_TRANSACTION))) {
					return QueuedActionResponseDto.builder()
							.responseCode("03")
							.responseCode("User unauthorized for requested action")
							.build();
				}
			}
			case ADD_CLIENT_ACCOUNT, REMOVE_CLIENT_ACCOUNT -> {
				if (!WebUtil.hasPermission(String.valueOf(ROLE_BACK_OFFICE_SUPERVISOR))) {
					return QueuedActionResponseDto.builder()
							.responseCode("03")
							.responseCode("User unauthorized for requested action")
							.build();
				}
			}
			default -> {
				return QueuedActionResponseDto.builder()
						.responseCode("03")
						.responseCode("User unauthorized for requested action")
						.build();
			}
		}

		//check if user has not already approved  / rejected action
		var userApprovalOptional = queuedAction.getActionEvents()
				.stream().filter(event -> event.getCreatedBy().equalsIgnoreCase(WebUtil.getUserId()))
				.findFirst();

		if (userApprovalOptional.isPresent()) {
			return QueuedActionResponseDto.builder()
					.responseCode("06")
					.responseCode(String.format("User already %s requested actioned ",
							userApprovalOptional.get().getStatus()))
					.build();
		}

		//save queued action event
		var queuedActionEvent = QueuedActionEvent.builder()
				.token(request.getToken())
				.message(request.getMessage())
				.status(request.getStatus())
				.createdBy(WebUtil.getUserId())
				.reference(request.getReference())
				.build();

		queuedAction.getActionEvents().add(queuedActionEvent);
		actionService.updateAsync(queuedAction);

		//if rejected then return
		if (ApprovalStatus.REJECTED == queuedActionEvent.getStatus()) {
			//todo send notification to stakeholders
			return QueuedActionResponseDto.builder()
					.responseCode("02")
					.responseCode("Request has successfully been rejected")
					.build();
		}

		//based on auth type, work out approval and return approved/partially approved
		var participantOptional = participantService.findById(queuedAction.getClientId());

		if (participantOptional.isEmpty()) {
			return QueuedActionResponseDto.builder()
					.responseCode("06")
					.responseCode("Invalid client id provided")
					.build();
		}

		var participant = participantOptional.get();

		//todo send notification to stakeholders for all cases
		switch (participant.getAuthType()) {
			case SIMPLE -> {
				return QueuedActionResponseDto.builder()
						.responseCode("00")
						.responseCode("Request approved")
						.build();

			}
			case BASIC -> {
				// if user is not the initiator then approve otherwise reject
				return !queuedAction.getCreatedBy().equalsIgnoreCase(WebUtil.getUserId()) ?
						QueuedActionResponseDto.builder()
								.responseCode("00")
								.responseCode("Request approved")
								.build() :
						QueuedActionResponseDto.builder()
								.responseCode("03")
								.responseCode("User unauthorized to initiate and approved same request")
								.build();
			}
			case EXTENDED -> {
				// reject if user is the initiator
				if (queuedAction.getCreatedBy().equalsIgnoreCase(WebUtil.getUserId())) {
					return QueuedActionResponseDto.builder()
							.responseCode("03")
							.responseCode("User unauthorized to initiate and approved same request")
							.build();
				}

				// get partially approval status
				var isPartiallyApproved = queuedAction.getActionEvents()
						.stream().anyMatch(event -> ApprovalStatus.APPROVED == event.getStatus());


				// if partially approved then approve, otherwise partially approve
				return isPartiallyApproved ?
						QueuedActionResponseDto.builder()
								.responseCode("00")
								.responseCode("Request approved")
								.build() :
						QueuedActionResponseDto.builder()
								.responseCode("01")
								.responseCode("Request has been partially approved")
								.build();
			}
		}

		return QueuedActionResponseDto.builder()
				.responseCode("03")
				.responseCode("User unauthorized to initiate and approved same request")
				.build();
	}

	@SneakyThrows
	private void validateQueuedAction(QueuedAction actionRequest) {

		List<QueuedAction> pendingQueuedActions =
				actionService.getPendingQueuedActions(actionRequest.getCreatedBy(),
						actionRequest.getAction());

		if (pendingQueuedActions.size() >= serviceConfig.getMaxUserPendingActions()) {
			throw new ValidationException("Your account has many pending authorization requests. Please contact support for help or try again later");
		}
	}
}
