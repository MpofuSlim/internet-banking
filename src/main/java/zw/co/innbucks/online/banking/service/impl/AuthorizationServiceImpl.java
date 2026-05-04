package zw.co.innbucks.online.banking.service.impl;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import zw.co.innbucks.core.dto.auth.ActionTokenRequestDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.ApprovalState;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.QueuedActionEvent;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.TokenService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.List;
import java.util.Objects;

import static zw.co.innbucks.online.banking.domain.enums.TokenDeliveryChannel.EMAIL;
import static zw.co.innbucks.online.banking.domain.enums.TokenDeliveryChannel.SMS;
import static zw.co.innbucks.online.banking.util.ServiceUtils.validateResendAttempts;

@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class AuthorizationServiceImpl implements AuthorizationService {

	public static final String             SAME_INITIATOR_AND_APPROVER_ERROR =
			"User unauthorized to initiate and authorize the same request";
	public static final String             REQUEST_APPROVED_MESSAGE           = "Request was approved";
	public static final String             REQUEST_PARTIALLY_APPROVED_MESSAGE = "Request is partially approved";
	public static final String             REQUEST_REJECTED_MESSAGE           = "Request was rejected";
	final               TokenService       tokenService;
	final               ActionService      actionService;
	final               ServiceConfig      serviceConfig;
	final               ParticipantService participantService;
	final               UserService        userService;

	@Override
	public ActionResponseDto initiateAction(QueuedAction actionRequest) {

		if (Action.TRANSACTION == actionRequest.getAction() || Action.BATCH_PAYMENT == actionRequest.getAction()) {

			boolean isClientInitiator = WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT))
					&& WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION));

			boolean isBackOfficeInitiator = WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_BACK_OFFICE))
					&& (WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_BACK_OFFICE_TELLER))
							|| WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_BACK_OFFICE_OPERATIONS_OFFICER)));

			if (!isClientInitiator && !isBackOfficeInitiator) {
				return ActionResponseDto.builder()
						.responseCode("03")
						.responseDescription("User unauthorized for requested action")
						.build();
			}
		}

		//validate queued action
		validateQueuedAction(actionRequest);

		var participantOptional = participantService.get(actionRequest.getClientId());

		if (participantOptional.isEmpty()) {
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription("Invalid client id provided")
					.build();
		}

		if (Action.AUTH != actionRequest.getAction()) {
			/* this is needed in case the client auth type or two-factor auth changes,
			/ the action can still be proceed with the auth flow that was there when it was created
			 */
			actionRequest.setAuthType(participantOptional.get().getAuthType());
			actionRequest.setTwoFactorAuthEnabled(participantOptional.get().isTwoFactorAuthEnabled());
		}

		//save action
		actionRequest = actionService.post(actionRequest);

		//returned queued action response
		return ActionResponseDto.builder()
				.action(actionRequest.getAction())
				.actionId(actionRequest.getId())
				.resourceId(actionRequest.getResourceId())
				.responseCode("00")
				.responseDescription("Request initiated and now pending authorization")
				.build();
	}

	@Override
	public ActionResponseDto initiateActionApproval(QueuedAction queuedAction) {

		//validate user permission
		boolean isClientApprover = WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT)) &&
				WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION));
		boolean isBackOfficeSupervisor = WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_BACK_OFFICE)) &&
				(WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_BACK_OFFICE_TELLER_SUPERVISOR)) ||
						WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_BACK_OFFICE_OPERATIONS_SUPERVISOR)));

		if (!isClientApprover && !isBackOfficeSupervisor) {
			return ActionResponseDto.builder()
					.responseCode("03")
					.responseDescription("User unauthorized for requested action")
					.build();
		}

		// Enforce back office team segregation: Teller → Teller Supervisor, Operations → Operations Supervisor
		if (isBackOfficeSupervisor) {
			var initiatorOptional = userService.get(queuedAction.getCreatedBy());
			if (initiatorOptional.isEmpty()) {
				return ActionResponseDto.builder()
						.responseCode("06")
						.responseDescription("Failed to locate transaction initiator")
						.build();
			}
			var initiator = initiatorOptional.get();

			boolean initiatorIsTeller = initiator.getPermissions().stream()
					.anyMatch(p -> p.getName() == SystemPermission.ROLE_BACK_OFFICE_TELLER);
			boolean initiatorIsOperations = initiator.getPermissions().stream()
					.anyMatch(p -> p.getName() == SystemPermission.ROLE_BACK_OFFICE_OPERATIONS_OFFICER);

			boolean approverIsTellerSupervisor = WebUtil.hasPermission(
					String.valueOf(SystemPermission.ROLE_BACK_OFFICE_TELLER_SUPERVISOR));
			boolean approverIsOperationsSupervisor = WebUtil.hasPermission(
					String.valueOf(SystemPermission.ROLE_BACK_OFFICE_OPERATIONS_SUPERVISOR));

			if (initiatorIsTeller && !approverIsTellerSupervisor) {
				return ActionResponseDto.builder()
						.responseCode("03")
						.responseDescription("Only teller supervisor can approve or reject teller transactions")
						.build();
			}

			if (initiatorIsOperations && !approverIsOperationsSupervisor) {
				return ActionResponseDto.builder()
						.responseCode("03")
						.responseDescription("Only operations supervisor can approve or reject operations transactions")
						.build();
			}
		}

		if (AuthType.SIMPLE != queuedAction.getAuthType() &&
				queuedAction.getCreatedBy().equalsIgnoreCase(WebUtil.getUserId())) {
			return ActionResponseDto.builder()
					.responseCode("03")
					.responseDescription(SAME_INITIATOR_AND_APPROVER_ERROR)
					.build();
		}

		if (AuthType.EXTENDED == queuedAction.getAuthType()) {
			//check if user has not already approved  / rejected action
			var userApprovalOptional = queuedAction.getActionEvents()
					.stream().filter(event -> event.getCreatedBy().equalsIgnoreCase(WebUtil.getUserId()))
					.findFirst();

			if (userApprovalOptional.isPresent()) {
				return ActionResponseDto.builder()
						.responseCode("03")
						.responseDescription(String.format("The user has already %s this request",
								userApprovalOptional.get().getStatus().toString().toLowerCase()))
						.build();
			}
		}

		// generate token
		var deliveryChannel = Objects.requireNonNull(WebUtil.getCurrentUser()).getPreferedTokenDeliveryChannel();
		var actionAuthToken = tokenService.generateAndSaveToken(queuedAction, deliveryChannel, 0);

		//returned queued action response
		var deliveryChannelDisplay = deliveryChannel == EMAIL ? "email" : "phone via SMS";
		return ActionResponseDto.builder()
				.action(queuedAction.getAction())
				.actionId(queuedAction.getId())
				.deliveryChannel(deliveryChannelDisplay)
				.resourceId(queuedAction.getResourceId())
				.reference(actionAuthToken.getReference())
				.twoFactorAuthEnabled(queuedAction.isTwoFactorAuthEnabled())
				.responseCode("00")
				.responseDescription("Request initiated and now pending authorization")
				.build();
	}

	@Override
	public ActionResponseDto authorizeAction(ActionApprovalRequest request, QueuedAction queuedAction) {

		//validate if queued action is still valid
		if ((Objects.nonNull(request.getResourceEntryId()) && queuedAction.getStatus() != ActionStatus.PENDING)
				|| (queuedAction.getStatus() != ActionStatus.PENDING &&
				queuedAction.getStatus() != ActionStatus.PARTIALLY_APPROVED)) {
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription(String.format("Operation not allowed, requested is already: %s",
							queuedAction.getStatus()))
					.build();
		}

		//check whether user has permissions to action
		boolean isClientApprover = WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT)) &&
				WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION));
		boolean isBackOfficeSupervisor = WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_BACK_OFFICE)) &&
				(WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_BACK_OFFICE_TELLER_SUPERVISOR)) ||
						WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_BACK_OFFICE_OPERATIONS_SUPERVISOR)));

		switch (queuedAction.getAction()) {
			case AUTH -> {
				// all users should be able to process auth action
			}
			case TRANSACTION, BATCH_PAYMENT, SERVICE_REQUEST, ADD_BENEFICIARY, STANDING_ORDER, INVOICE_DISCOUNTING -> {
				if (!isClientApprover && !isBackOfficeSupervisor) {
					return ActionResponseDto.builder()
							.responseCode("03")
							.responseDescription("User unauthorized for requested action")
							.build();
				}

				// Enforce back office team segregation: Teller → Teller Supervisor, Operations → Operations Supervisor
				if (isBackOfficeSupervisor) {
					var initiatorOptional = userService.get(queuedAction.getCreatedBy());
					if (initiatorOptional.isEmpty()) {
						return ActionResponseDto.builder()
								.responseCode("06")
								.responseDescription("Failed to locate transaction initiator")
								.build();
					}
					var initiator = initiatorOptional.get();

					boolean initiatorIsTeller = initiator.getPermissions().stream()
							.anyMatch(p -> p.getName() == SystemPermission.ROLE_BACK_OFFICE_TELLER);
					boolean initiatorIsOperations = initiator.getPermissions().stream()
							.anyMatch(p -> p.getName() == SystemPermission.ROLE_BACK_OFFICE_OPERATIONS_OFFICER);

					boolean approverIsTellerSupervisor = WebUtil.hasPermission(
							String.valueOf(SystemPermission.ROLE_BACK_OFFICE_TELLER_SUPERVISOR));
					boolean approverIsOperationsSupervisor = WebUtil.hasPermission(
							String.valueOf(SystemPermission.ROLE_BACK_OFFICE_OPERATIONS_SUPERVISOR));

					if (initiatorIsTeller && !approverIsTellerSupervisor) {
						return ActionResponseDto.builder()
								.responseCode("03")
								.responseDescription("Only teller supervisor can approve teller transactions")
								.build();
					}
					if (initiatorIsOperations && !approverIsOperationsSupervisor) {
						return ActionResponseDto.builder()
								.responseCode("03")
								.responseDescription("Only operations supervisor can approve operations transactions")
								.build();
					}
				}
			}
			case ADD_CLIENT_ACCOUNT, REMOVE_CLIENT_ACCOUNT -> {
				if (!WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_BACK_OFFICE_SYSTEM_SUPPORT)) &&
						!WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_BACK_OFFICE_SYSTEM_SUPPORT_SUPERVISOR)) &&
						!WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_ADMIN))) {
					return ActionResponseDto.builder()
							.responseCode("03")
							.responseDescription("User unauthorized for requested action")
							.build();
				}
			}
			default -> {
				return ActionResponseDto.builder()
						.responseCode("03")
						.responseDescription("User unauthorized for requested action")
						.build();
			}
		}

		//check if user has not already approved  / rejected action
		var userApprovalOptional = queuedAction.getActionEvents()
				.stream().filter(event -> event.getCreatedBy().equalsIgnoreCase(WebUtil.getUserId()))
				.findFirst();

		if (userApprovalOptional.isPresent()) {
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription(String.format("The user has already %s this request",
							userApprovalOptional.get().getStatus().toString().toLowerCase()))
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

		//resource entry approval do not affect queued action state so do not save
		if (!queuedAction.isResourceEntry()) {
			queuedAction.getActionEvents().add(queuedActionEvent);
			queuedAction = actionService.put(queuedAction);
		}

		if (Action.AUTH == queuedAction.getAction()) {
			return processSimpleApproval(request, queuedAction, queuedActionEvent);
		} else {
			//based on auth type, work out approval and return approved/partially approved
			var participantOptional = participantService.get(queuedAction.getClientId());

			if (participantOptional.isEmpty()) {
				return ActionResponseDto.builder()
						.responseCode("06")
						.responseDescription("Invalid client id provided")
						.build();
			}

			var participant = participantOptional.get();

			//todo send notification to stakeholders for all cases
			switch (participant.getAuthType()) {
				case SIMPLE -> {
					return processSimpleApproval(request, queuedAction, queuedActionEvent);
				}
				case BASIC -> {
					return processBasicApproval(request, queuedAction, queuedActionEvent);
				}
				case EXTENDED -> {
					return processExtendedApproval(request, queuedAction, queuedActionEvent);
				}
				default -> {
					return ActionResponseDto.builder()
							.responseCode("03")
							.responseDescription("User unauthorized to initiate and approved same request")
							.build();
				}
			}
		}
	}

	@Override
	public ActionResponseDto resendActionToken(ActionTokenRequestDto request, boolean userAlternativeDeliveryChannel) {

		//get action and current token
		var queuedAction = actionService.getAndValidateAction(request.getActionId(), WebUtil.getParticipantId());
		var currentAuthToken = tokenService.getAndValidateToken(queuedAction.getId(), request.getReference());
		validateResendAttempts(currentAuthToken.getResendAttempts(), serviceConfig.getMaxTokenResendAttempts());

		var deliveryChannel = currentAuthToken.getDeliveryChannel();

		if (userAlternativeDeliveryChannel) {
			deliveryChannel = deliveryChannel == EMAIL ? SMS : EMAIL;
		}

		// generate new token
		var newAuthToken = tokenService.generateAndSaveToken(queuedAction, deliveryChannel,
				currentAuthToken.getResendAttempts() + 1);

		// invalidate previous token
		tokenService.invalidateToken(currentAuthToken);
		var deliveryChannelDisplay = deliveryChannel == EMAIL ? "email" : "phone via SMS";

		//respond
		return ActionResponseDto.builder()
				.responseCode("000")
				.actionId(queuedAction.getId())
				.action(queuedAction.getAction())
				.reference(newAuthToken.getReference())
				.deliveryChannel(deliveryChannelDisplay)
				.responseDescription("Request authorization token regenerated")
				.build();
	}

	@Override
	public void clearPendingAuthActions(String userId) {

		actionService.clearPendingAuthActions(userId);
	}

	private ActionResponseDto processSimpleApproval(ActionApprovalRequest request,
	                                                QueuedAction queuedAction,
	                                                QueuedActionEvent queuedActionEvent) {

		var response = ActionResponseDto.builder().build();

		if (ApprovalStatus.APPROVED == request.getStatus()) {

			//validate token only for approval and if queued action has two-factor auth enabled
			if (queuedAction.isTwoFactorAuthEnabled()){
				tokenService.verifyAndValidateActionToken(request);
			}

			queuedAction.setStatus(ActionStatus.APPROVED);
			queuedActionEvent.setResponseDescription(REQUEST_APPROVED_MESSAGE);
			response.setResponseCode("00");
			response.setResponseDescription(REQUEST_APPROVED_MESSAGE);
		} else {
			//resource entry approval do not affect queued action state so do not update
			if (!queuedAction.isResourceEntry()) {
				queuedAction.setStatus(ActionStatus.REJECTED);
			}

			queuedActionEvent.setResponseDescription(REQUEST_REJECTED_MESSAGE);
			response.setResponseCode("02");
			response.setResponseDescription(REQUEST_REJECTED_MESSAGE);
		}

		queuedActionEvent.setState(ApprovalState.COMPLETED);
		actionService.put(queuedAction);

		return response;
	}

	private ActionResponseDto processBasicApproval(ActionApprovalRequest request,
	                                               QueuedAction queuedAction,
	                                               QueuedActionEvent queuedActionEvent) {
		//validate if initiator is not the current user
		if (queuedAction.getCreatedBy().equalsIgnoreCase(WebUtil.getUserId())) {
			queuedActionEvent.setState(ApprovalState.FAILED);
			queuedActionEvent.setResponseDescription(SAME_INITIATOR_AND_APPROVER_ERROR);
			actionService.put(queuedAction);
			return ActionResponseDto.builder()
					.responseCode("03")
					.responseDescription(SAME_INITIATOR_AND_APPROVER_ERROR)
					.build();
		}

		return processSimpleApproval(request, queuedAction, queuedActionEvent);
	}

	private ActionResponseDto processExtendedApproval(ActionApprovalRequest request, QueuedAction queuedAction,
	                                                  QueuedActionEvent queuedActionEvent) {

		var response = ActionResponseDto.builder().build();

		//validate if initiator is not the current user
		if (queuedAction.getCreatedBy().equalsIgnoreCase(WebUtil.getUserId())) {
			queuedActionEvent.setState(ApprovalState.FAILED);
			queuedActionEvent.setResponseDescription(SAME_INITIATOR_AND_APPROVER_ERROR);
			response.setResponseCode("03");
			response.setResponseDescription(SAME_INITIATOR_AND_APPROVER_ERROR);
		} else {

			if (ApprovalStatus.APPROVED == request.getStatus()) {
				//validate token only for approval and if queued action has two-factor auth enabled
				if (queuedAction.isTwoFactorAuthEnabled()){
					tokenService.verifyAndValidateActionToken(request);
				}

				// get partially approval status
				var isPartiallyApproved = queuedAction.getActionEvents()
						.stream().anyMatch(event -> !event.getCreatedBy().equalsIgnoreCase(WebUtil.getUserId()) &&
								ApprovalStatus.APPROVED == event.getStatus());

				if (isPartiallyApproved) {
					queuedAction.setStatus(ActionStatus.APPROVED);
					queuedActionEvent.setResponseDescription(REQUEST_APPROVED_MESSAGE);
					response.setResponseCode("00");
					response.setResponseDescription(REQUEST_APPROVED_MESSAGE);
				} else {
					queuedAction.setStatus(ActionStatus.PARTIALLY_APPROVED);
					queuedActionEvent.setResponseDescription(REQUEST_PARTIALLY_APPROVED_MESSAGE);
					response.setResponseCode("01");
					response.setResponseDescription(REQUEST_PARTIALLY_APPROVED_MESSAGE);
					queuedActionEvent.setResponseDescription(
							REQUEST_PARTIALLY_APPROVED_MESSAGE);
				}
			} else {

				//resource entry approval do not affect queued action state so do not update
				if (!queuedAction.isResourceEntry()) {
					queuedAction.setStatus(ActionStatus.REJECTED);
				}

				queuedActionEvent.setResponseDescription(REQUEST_REJECTED_MESSAGE);
				response.setResponseCode("02");
				response.setResponseDescription(REQUEST_REJECTED_MESSAGE);
			}
		}

		queuedActionEvent.setState(ApprovalState.COMPLETED);
		actionService.put(queuedAction);
		return response;
	}

	@SneakyThrows
	private void validateQueuedAction(QueuedAction actionRequest) {

		List<QueuedAction> pendingQueuedActions =
				actionService.getQueuedActionsByStatus(actionRequest.getCreatedBy(),
						actionRequest.getAction(), ActionStatus.PENDING);

		if (pendingQueuedActions.size() >= serviceConfig.getMaxUserPendingActions()) {
			throw new ValidationException("You have reached the limit for pending requests awaiting approval or " +
					"cancellation. Please review your requests or contact support for assistance.");
		}
	}
}
