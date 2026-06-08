package zw.co.innbucks.online.banking.service.impl;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import zw.co.innbucks.core.dto.auth.ActionTokenRequestDto;
import zw.co.innbucks.core.dto.enums.Currency;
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
import zw.co.innbucks.online.banking.repository.ApprovalTierRepository;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.ApprovalTierService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.TokenService;
import zw.co.innbucks.online.banking.util.ServiceUtils;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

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

	// Response codes — extracted from inline string literals scattered throughout this class.
	// Values match what existing callers parse (e.g. client-side toaster routing).
	static final String RESPONSE_SUCCESS       = "00";
	static final String RESPONSE_PARTIAL       = "01";
	static final String RESPONSE_REJECTED      = "02";
	static final String RESPONSE_FORBIDDEN     = "03";
	static final String RESPONSE_STATE_INVALID = "06";

	final               TokenService         tokenService;
	final               ActionService        actionService;
	final               ServiceConfig        serviceConfig;
	final               ParticipantService   participantService;
	final               UserService          userService;
	final               ApprovalTierService  approvalTierService;
	final               NotificationService  notificationService;

	@Override
	public ActionResponseDto initiateAction(QueuedAction actionRequest, BigDecimal amount, Currency currency) {
		return initiateActionInternal(actionRequest, amount, currency);
	}

	@Override
	public ActionResponseDto initiateAction(QueuedAction actionRequest) {
		return initiateActionInternal(actionRequest, null, null);
	}

	private ActionResponseDto initiateActionInternal(QueuedAction actionRequest,
	                                                 BigDecimal amount, Currency currency) {

		if (Action.TRANSACTION == actionRequest.getAction() || Action.BATCH_PAYMENT == actionRequest.getAction()) {

			boolean isClientInitiator = WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT))
					&& WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION));

			boolean isBackOfficeInitiator = WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_BACK_OFFICE))
					&& (WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_BACK_OFFICE_TELLER))
							|| WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_BACK_OFFICE_OPERATIONS_OFFICER)));

			if (!isClientInitiator && !isBackOfficeInitiator) {
				return ActionResponseDto.builder()
						.responseCode(RESPONSE_FORBIDDEN)
						.responseDescription("User unauthorized for requested action")
						.build();
			}
		}

		//validate queued action
		validateQueuedAction(actionRequest);

		var participantOptional = participantService.get(actionRequest.getClientId());

		if (participantOptional.isEmpty()) {
			return ActionResponseDto.builder()
					.responseCode(RESPONSE_STATE_INVALID)
					.responseDescription("Invalid client id provided")
					.build();
		}

		if (Action.AUTH != actionRequest.getAction()) {
			/* this is needed in case the client auth type or two-factor auth changes,
			/ the action can still be proceed with the auth flow that was there when it was created
			 */
			actionRequest.setAuthType(participantOptional.get().getAuthType());
			actionRequest.setTwoFactorAuthEnabled(participantOptional.get().isTwoFactorAuthEnabled());
			actionRequest.setParallelApproval(participantOptional.get().isParallelApproval());

			// TIERED tier tracking. If the caller passed amount + currency (amount-bearing actions
			// — Transaction, Batch, CashInstruction, Standing-Order execution), compute the required
			// tier here so callers don't need to know about ApprovalTierService. Actions with no
			// monetary amount — add beneficiary, add/remove account, standing-order setup — default
			// to Tier 1 instead.
			if (AuthType.TIERED == actionRequest.getAuthType()) {
				if (actionRequest.getRequiredTier() == null) {
					if (amount != null && currency != null) {
						int tier = approvalTierService.determineRequiredTier(
								actionRequest.getClientId(), amount, currency);
						actionRequest.setRequiredTier(tier);
					} else if (isAmountLessAction(actionRequest.getAction())) {
						actionRequest.setRequiredTier(1);
					} else {
						return ActionResponseDto.builder()
								.responseCode(RESPONSE_STATE_INVALID)
								.responseDescription("Approval tier could not be determined for this action")
								.build();
					}
				}
				// Sequential mode advances currentTier as tiers complete; parallel mode leaves
				// currentTier null because no single tier is "current" — all are open at once.
				actionRequest.setCurrentTier(actionRequest.isParallelApproval() ? null : 1);

				// Snapshot each tier's required-approval count now. Progression reads quorum from
				// this snapshot, never live tier config, so a later back-office edit can't change
				// (or auto-complete) an action already in flight — point-in-time policy binding.
				actionRequest.setTierQuorumSnapshot(approvalTierService.captureQuorumSnapshot(
						actionRequest.getClientId(), actionRequest.getRequiredTier()));
			}
		}

		//save action
		actionRequest = actionService.post(actionRequest);

		//returned queued action response
		return ActionResponseDto.builder()
				.action(actionRequest.getAction())
				.actionId(actionRequest.getId())
				.resourceId(actionRequest.getResourceId())
				.responseCode(RESPONSE_SUCCESS)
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
					.responseCode(RESPONSE_FORBIDDEN)
					.responseDescription("User unauthorized for requested action")
					.build();
		}

		Optional<ActionResponseDto> segregationError = validateBackOfficeSegregation(queuedAction);
		if (segregationError.isPresent()) {
			return segregationError.get();
		}

		if (AuthType.SIMPLE != queuedAction.getAuthType() && isInitiatorActing(queuedAction)) {
			return ActionResponseDto.builder()
					.responseCode(RESPONSE_FORBIDDEN)
					.responseDescription(SAME_INITIATOR_AND_APPROVER_ERROR)
					.build();
		}

		// EXTENDED — one approval per user per request (max 2 approvers anyway, but the rule
		// is explicit). TIERED extends this to one approval per user across ALL tiers, so a
		// Director who approves at Tier 1 cannot also stand in as a Tier 2 approver.
		if (AuthType.EXTENDED == queuedAction.getAuthType()
				|| AuthType.TIERED == queuedAction.getAuthType()) {
			Optional<QueuedActionEvent> prior = findUserPriorEvent(queuedAction);
			if (prior.isPresent()) {
				return ActionResponseDto.builder()
						.responseCode(RESPONSE_FORBIDDEN)
						.responseDescription(String.format("The user has already %s this request",
								prior.get().getStatus().toString().toLowerCase()))
						.build();
			}
		}

		// TIERED eligibility. Sequential mode requires the user to be in the current tier's
		// group; parallel mode accepts membership in any tier. Re-checked at authorize time
		// because group membership can change between token issue and submit.
		if (AuthType.TIERED == queuedAction.getAuthType()) {
			boolean eligible = queuedAction.isParallelApproval()
					? approvalTierService.isEligibleApproverForAnyTier(
							queuedAction.getClientId(), WebUtil.getUserId())
					: approvalTierService.isEligibleApprover(
							queuedAction.getClientId(), WebUtil.getUserId(),
							queuedAction.getCurrentTier());
			if (!eligible) {
				return ActionResponseDto.builder()
						.responseCode(RESPONSE_FORBIDDEN)
						.responseDescription(queuedAction.isParallelApproval()
								? "You are not in any approver group for this client"
								: "You are not in the approver group for the current tier")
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
				.responseCode(RESPONSE_SUCCESS)
				.responseDescription("Request initiated and now pending authorization")
				.build();
	}

	@Override
	public ActionResponseDto authorizeAction(ActionApprovalRequest request, QueuedAction queuedAction) {

		// Serialize concurrent approvals of the SAME action with a pessimistic row lock: a second
		// approver waits for the first to commit, then decides on the committed state — so two
		// approvers can't both count as "the Nth approval" and double-advance a tier. @Version alone
		// isn't reliable here: AbstractJpaCrudService.put() re-reads and copies the stale version
		// back. Fall back to the passed instance if the lock fetch finds nothing (defensive).
		QueuedAction passedAction = queuedAction;
		queuedAction = actionService.lockForApproval(passedAction.getId()).orElse(passedAction);
		// isResourceEntry is a @Transient flag the caller sets (batch-entry approvals); the locked
		// re-read wouldn't carry it, so preserve it on the instance we now work with.
		queuedAction.setResourceEntry(passedAction.isResourceEntry());

		//validate if queued action is still valid. Resource-entry actions are only approvable
		// while PENDING. Everything else is approvable while in any non-terminal state — which for
		// TIERED includes the per-tier intermediate states (TIER_*_PARTIAL / TIER_*_APPROVED), not
		// just PARTIALLY_APPROVED. Sequential tiered progression never sets PARTIALLY_APPROVED, so
		// omitting the tiered states here rejected every approval after the first.
		boolean resourceEntry = Objects.nonNull(request.getResourceEntryId());
		boolean approvable = resourceEntry
				? queuedAction.getStatus() == ActionStatus.PENDING
				: isApprovableStatus(queuedAction.getStatus());
		if (!approvable) {
			return ActionResponseDto.builder()
					.responseCode(RESPONSE_STATE_INVALID)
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
			case TRANSACTION, BATCH_PAYMENT, SERVICE_REQUEST, ADD_BENEFICIARY, STANDING_ORDER -> {
				if (!isClientApprover && !isBackOfficeSupervisor) {
					return ActionResponseDto.builder()
							.responseCode(RESPONSE_FORBIDDEN)
							.responseDescription("User unauthorized for requested action")
							.build();
				}

				Optional<ActionResponseDto> segregationError = validateBackOfficeSegregation(queuedAction);
				if (segregationError.isPresent()) {
					return segregationError.get();
				}
			}
			case ADD_CLIENT_ACCOUNT, REMOVE_CLIENT_ACCOUNT -> {
				if (!WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_BACK_OFFICE_SYSTEM_SUPPORT)) &&
						!WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_BACK_OFFICE_SYSTEM_SUPPORT_SUPERVISOR)) &&
						!WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_ADMIN))) {
					return ActionResponseDto.builder()
							.responseCode(RESPONSE_FORBIDDEN)
							.responseDescription("User unauthorized for requested action")
							.build();
				}
			}
			default -> {
				return ActionResponseDto.builder()
						.responseCode(RESPONSE_FORBIDDEN)
						.responseDescription("User unauthorized for requested action")
						.build();
			}
		}

		// Defensive: same user cannot act twice. initiateActionApproval already enforces this
		// for EXTENDED / TIERED, but the safety net here covers all auth types + race conditions.
		Optional<QueuedActionEvent> prior = findUserPriorEvent(queuedAction);
		if (prior.isPresent()) {
			return ActionResponseDto.builder()
					.responseCode(RESPONSE_STATE_INVALID)
					.responseDescription(String.format("The user has already %s this request",
							prior.get().getStatus().toString().toLowerCase()))
					.build();
		}

		// TIERED — re-check eligibility at submit time. Group membership may have changed
		// between initiateActionApproval (token issue) and now; a stale token alone does not
		// justify approval.
		if (AuthType.TIERED == queuedAction.getAuthType()) {
			boolean eligibleAtSubmit = queuedAction.isParallelApproval()
					? approvalTierService.isEligibleApproverForAnyTier(
							queuedAction.getClientId(), WebUtil.getUserId())
					: approvalTierService.isEligibleApprover(
							queuedAction.getClientId(), WebUtil.getUserId(),
							queuedAction.getCurrentTier());
			if (!eligibleAtSubmit) {
				return ActionResponseDto.builder()
						.responseCode(RESPONSE_FORBIDDEN)
						.responseDescription(queuedAction.isParallelApproval()
								? "You are not in any approver group for this client"
								: "You are not in the approver group for the current tier")
						.build();
			}
		}

		// Factory stamps the per-event audit fields (ipAddress, userAgent) and tierLevel in
		// one place — every approval path uses it, so we don't drift across SIMPLE/BASIC/EXTENDED/TIERED.
		QueuedActionEvent queuedActionEvent = buildApprovalEvent(request, queuedAction);

		//resource entry approval do not affect queued action state so do not save
		if (!queuedAction.isResourceEntry()) {
			queuedAction.getActionEvents().add(queuedActionEvent);
			queuedAction = actionService.put(queuedAction);
		}

		if (Action.AUTH == queuedAction.getAction()) {
			return processSimpleApproval(request, queuedAction, queuedActionEvent);
		}

		// Dispatch on the QueuedAction's snapshotted authType (set at initiateAction),
		// NOT the live participant.authType. The captured snapshot ensures in-flight actions
		// complete under the rules that applied when they were initiated, even if BO has
		// since changed the participant's auth configuration.
		//todo send notification to stakeholders for all cases
		return switch (queuedAction.getAuthType()) {
			case SIMPLE   -> processSimpleApproval(request, queuedAction, queuedActionEvent);
			case BASIC    -> processBasicApproval(request, queuedAction, queuedActionEvent);
			case EXTENDED -> processExtendedApproval(request, queuedAction, queuedActionEvent);
			case TIERED   -> processTieredApproval(request, queuedAction, queuedActionEvent);
			default       -> ActionResponseDto.builder()
					.responseCode(RESPONSE_FORBIDDEN)
					.responseDescription("Unsupported authorization type")
					.build();
		};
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
			response.setResponseCode(RESPONSE_SUCCESS);
			response.setResponseDescription(REQUEST_APPROVED_MESSAGE);
		} else {
			//resource entry approval do not affect queued action state so do not update
			if (!queuedAction.isResourceEntry()) {
				queuedAction.setStatus(ActionStatus.REJECTED);
			}

			queuedActionEvent.setResponseDescription(REQUEST_REJECTED_MESSAGE);
			response.setResponseCode(RESPONSE_REJECTED);
			response.setResponseDescription(REQUEST_REJECTED_MESSAGE);
		}

		queuedActionEvent.setState(ApprovalState.COMPLETED);
		actionService.put(queuedAction);

		return response;
	}

	private ActionResponseDto processBasicApproval(ActionApprovalRequest request,
	                                               QueuedAction queuedAction,
	                                               QueuedActionEvent queuedActionEvent) {
		if (isInitiatorActing(queuedAction)) {
			queuedActionEvent.setState(ApprovalState.FAILED);
			queuedActionEvent.setResponseDescription(SAME_INITIATOR_AND_APPROVER_ERROR);
			actionService.put(queuedAction);
			return ActionResponseDto.builder()
					.responseCode(RESPONSE_FORBIDDEN)
					.responseDescription(SAME_INITIATOR_AND_APPROVER_ERROR)
					.build();
		}

		return processSimpleApproval(request, queuedAction, queuedActionEvent);
	}

	private ActionResponseDto processExtendedApproval(ActionApprovalRequest request, QueuedAction queuedAction,
	                                                  QueuedActionEvent queuedActionEvent) {

		var response = ActionResponseDto.builder().build();

		if (isInitiatorActing(queuedAction)) {
			queuedActionEvent.setState(ApprovalState.FAILED);
			queuedActionEvent.setResponseDescription(SAME_INITIATOR_AND_APPROVER_ERROR);
			response.setResponseCode(RESPONSE_FORBIDDEN);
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
					response.setResponseCode(RESPONSE_SUCCESS);
					response.setResponseDescription(REQUEST_APPROVED_MESSAGE);
				} else {
					queuedAction.setStatus(ActionStatus.PARTIALLY_APPROVED);
					queuedActionEvent.setResponseDescription(REQUEST_PARTIALLY_APPROVED_MESSAGE);
					response.setResponseCode(RESPONSE_PARTIAL);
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
				response.setResponseCode(RESPONSE_REJECTED);
				response.setResponseDescription(REQUEST_REJECTED_MESSAGE);
			}
		}

		queuedActionEvent.setState(ApprovalState.COMPLETED);
		actionService.put(queuedAction);
		return response;
	}

	private ActionResponseDto processTieredApproval(ActionApprovalRequest request,
	                                                QueuedAction queuedAction,
	                                                QueuedActionEvent queuedActionEvent) {

		var response = ActionResponseDto.builder().build();

		if (isInitiatorActing(queuedAction)) {
			queuedActionEvent.setState(ApprovalState.FAILED);
			queuedActionEvent.setResponseDescription(SAME_INITIATOR_AND_APPROVER_ERROR);
			response.setResponseCode(RESPONSE_FORBIDDEN);
			response.setResponseDescription(SAME_INITIATOR_AND_APPROVER_ERROR);
			queuedActionEvent.setState(ApprovalState.COMPLETED);
			actionService.put(queuedAction);
			return response;
		}

		if (ApprovalStatus.APPROVED == request.getStatus()) {
			// 2FA verification before any state mutation
			if (queuedAction.isTwoFactorAuthEnabled()) {
				tokenService.verifyAndValidateActionToken(request);
			}

			if (queuedAction.isParallelApproval()) {
				// Parallel mode — completion checks every tier's quorum simultaneously.
				// No tier-specific status; intermediate state is plain PARTIALLY_APPROVED.
				if (approvalTierService.isParallelComplete(queuedAction)) {
					queuedAction.setStatus(ActionStatus.APPROVED);
					queuedActionEvent.setResponseDescription(REQUEST_APPROVED_MESSAGE);
					response.setResponseCode(RESPONSE_SUCCESS);
					response.setResponseDescription(REQUEST_APPROVED_MESSAGE);
				} else {
					queuedAction.setStatus(ActionStatus.PARTIALLY_APPROVED);
					queuedActionEvent.setResponseDescription(REQUEST_PARTIALLY_APPROVED_MESSAGE);
					response.setResponseCode(RESPONSE_PARTIAL);
					response.setResponseDescription(REQUEST_PARTIALLY_APPROVED_MESSAGE);
				}
			} else {
				// Sequential mode — count approvals at the current tier. The just-added event
				// is already on actionEvents (added by authorizeAction before dispatch).
				Integer currentTier = queuedAction.getCurrentTier();
				Integer requiredTier = queuedAction.getRequiredTier();
				long approvedAtCurrentTier = queuedAction.getActionEvents().stream()
						.filter(e -> ApprovalStatus.APPROVED == e.getStatus())
						.filter(e -> Objects.equals(currentTier, e.getTierLevel()))
						.count();

				int requiredAtCurrentTier = requiredApprovalsFor(queuedAction, currentTier);

				if (approvedAtCurrentTier >= requiredAtCurrentTier) {
					// Tier complete — either advance or finalise
					if (Objects.equals(currentTier, requiredTier)) {
						queuedAction.setStatus(ActionStatus.APPROVED);
						queuedActionEvent.setResponseDescription(REQUEST_APPROVED_MESSAGE);
						response.setResponseCode(RESPONSE_SUCCESS);
						response.setResponseDescription(REQUEST_APPROVED_MESSAGE);
					} else {
						queuedAction.setStatus(tierApprovedStatus(currentTier));
						queuedAction.setCurrentTier(currentTier + 1);
						queuedActionEvent.setResponseDescription(REQUEST_PARTIALLY_APPROVED_MESSAGE);
						response.setResponseCode(RESPONSE_PARTIAL);
						response.setResponseDescription(REQUEST_PARTIALLY_APPROVED_MESSAGE);
						// New tier just became current — notify its approver group.
						notifyTierApprovers(queuedAction);
					}
				} else {
					// Tier still in progress
					queuedAction.setStatus(tierPartialStatus(currentTier));
					queuedActionEvent.setResponseDescription(REQUEST_PARTIALLY_APPROVED_MESSAGE);
					response.setResponseCode(RESPONSE_PARTIAL);
					response.setResponseDescription(REQUEST_PARTIALLY_APPROVED_MESSAGE);
				}
			}
		} else {
			// Rejection at any tier is terminal — matches existing EXTENDED behaviour
			if (!queuedAction.isResourceEntry()) {
				queuedAction.setStatus(ActionStatus.REJECTED);
			}
			queuedActionEvent.setResponseDescription(REQUEST_REJECTED_MESSAGE);
			response.setResponseCode(RESPONSE_REJECTED);
			response.setResponseDescription(REQUEST_REJECTED_MESSAGE);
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

	// ---------------- shared helpers (refactor — was duplicated inline) ----------------

	// Back-office team segregation: a Teller Supervisor can only approve/reject a Teller's
	// transactions; an Operations Supervisor can only approve/reject an Operations Officer's
	// transactions. Empty Optional means OK; presence means a forbidden response.
	private Optional<ActionResponseDto> validateBackOfficeSegregation(QueuedAction queuedAction) {

		if (!WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_BACK_OFFICE))) {
			return Optional.empty();
		}
		boolean approverIsTellerSupervisor = WebUtil.hasPermission(
				String.valueOf(SystemPermission.ROLE_BACK_OFFICE_TELLER_SUPERVISOR));
		boolean approverIsOperationsSupervisor = WebUtil.hasPermission(
				String.valueOf(SystemPermission.ROLE_BACK_OFFICE_OPERATIONS_SUPERVISOR));
		if (!approverIsTellerSupervisor && !approverIsOperationsSupervisor) {
			return Optional.empty();
		}

		var initiatorOptional = userService.get(queuedAction.getCreatedBy());
		if (initiatorOptional.isEmpty()) {
			return Optional.of(ActionResponseDto.builder()
					.responseCode(RESPONSE_STATE_INVALID)
					.responseDescription("Failed to locate transaction initiator")
					.build());
		}
		var initiator = initiatorOptional.get();

		boolean initiatorIsTeller = initiator.getPermissions().stream()
				.anyMatch(p -> p.getName() == SystemPermission.ROLE_BACK_OFFICE_TELLER);
		boolean initiatorIsOperations = initiator.getPermissions().stream()
				.anyMatch(p -> p.getName() == SystemPermission.ROLE_BACK_OFFICE_OPERATIONS_OFFICER);

		if (initiatorIsTeller && !approverIsTellerSupervisor) {
			return Optional.of(ActionResponseDto.builder()
					.responseCode(RESPONSE_FORBIDDEN)
					.responseDescription("Only teller supervisor can approve or reject teller transactions")
					.build());
		}
		if (initiatorIsOperations && !approverIsOperationsSupervisor) {
			return Optional.of(ActionResponseDto.builder()
					.responseCode(RESPONSE_FORBIDDEN)
					.responseDescription("Only operations supervisor can approve or reject operations transactions")
					.build());
		}
		return Optional.empty();
	}


	// Actions with no monetary amount default to Tier 1 under TIERED. STANDING_ORDER here
	// refers to the SETUP action; individual executions are submitted as TRANSACTION (with
	// an amount). CASH_INSTRUCTION is NOT amount-less either — its caller passes amount +
	// currency so the standard tier-by-amount resolution applies.
	private static boolean isAmountLessAction(Action action) {
		return action == Action.ADD_BENEFICIARY
				|| action == Action.ADD_CLIENT_ACCOUNT
				|| action == Action.REMOVE_CLIENT_ACCOUNT
				|| action == Action.STANDING_ORDER;
	}

	private static boolean isInitiatorActing(QueuedAction queuedAction) {
		return queuedAction.getCreatedBy() != null
				&& queuedAction.getCreatedBy().equalsIgnoreCase(WebUtil.getUserId());
	}

	// Look up the current user's prior event on this action. Used for the "user has already
	// approved / rejected" rule — EXTENDED check at initiateActionApproval, the post-event
	// guard in authorizeAction, and the one-approval-per-user-across-tiers rule for TIERED.
	private static Optional<QueuedActionEvent> findUserPriorEvent(QueuedAction queuedAction) {
		String userId = WebUtil.getUserId();
		if (userId == null || queuedAction.getActionEvents() == null) {
			return Optional.empty();
		}
		return queuedAction.getActionEvents().stream()
				.filter(e -> userId.equalsIgnoreCase(e.getCreatedBy()))
				.findFirst();
	}

	// Factory for QueuedActionEvent — single place that audit (ip address, user agent) and
	// tier-level stamps land. Every approval path uses this so we don't drift across the
	// four processXxxApproval methods.
	private QueuedActionEvent buildApprovalEvent(ActionApprovalRequest request,
	                                             QueuedAction queuedAction) {
		Integer tierLevel = null;
		if (AuthType.TIERED == queuedAction.getAuthType()) {
			// Sequential mode: the event belongs to whichever tier is currently active.
			// Parallel mode: resolve to the LOWEST tier the user is in — multi-group users
			// (e.g. Directors in both Tier 2 and Tier 3) get counted toward the lower slot.
			tierLevel = queuedAction.isParallelApproval()
					? approvalTierService.resolveTierForApprover(
							queuedAction.getClientId(), WebUtil.getUserId())
					: queuedAction.getCurrentTier();
		}
		return QueuedActionEvent.builder()
				.token(request.getToken())
				.message(request.getMessage())
				.status(request.getStatus())
				.createdBy(WebUtil.getUserId())
				.reference(request.getReference())
				.tierLevel(tierLevel)
				.ipAddress(safeIp())
				.userAgent(safeUserAgent())
				.build();
	}

	private static String safeIp() {
		try { return WebUtil.getClientIpAddress(); } catch (Exception ignored) { return null; }
	}

	private static String safeUserAgent() {
		try {
			String ua = WebUtil.getUserAgent();
			return ua == null || ua.length() <= 512 ? ua : ua.substring(0, 512);
		} catch (Exception ignored) {
			return null;
		}
	}

	// Best-effort tier-advance notification. Fires AFTER sequential-mode tier advancement so
	// the new currentTier's approver group sees the request. Failures are logged and swallowed —
	// notification mishaps shouldn't roll back an otherwise-valid approval transition.
	private void notifyTierApprovers(QueuedAction queuedAction) {

		try {
			int tier = queuedAction.getCurrentTier();
			List<String> emails = approvalTierService.getTierApproverEmails(
					queuedAction.getClientId(), tier);
			if (emails.isEmpty()) {
				log.warn("Tier {} on participant {} has no email-addressable members — " +
						"approval will stall until membership is corrected",
						tier, queuedAction.getClientId());
				return;
			}
			String participantName = participantService.get(queuedAction.getClientId())
					.map(p -> p.getName())
					.orElse("");
			String actionRef = queuedAction.getId() == null ? ""
					: queuedAction.getId().substring(0, Math.min(queuedAction.getId().length(), 4));
			String subject = String.format("Tier %d Approval Needed | %s [%s]",
					tier, participantName, actionRef);
			String body = ServiceUtils.getTierApprovalNeededEmailNotification(participantName, tier);
			notificationService.sendEmail(emails.toArray(new String[0]), subject, body, true);
		} catch (Exception ex) {
			log.warn("Failed to send tier-advance notification for action {}: {}",
					queuedAction.getId(), ex.getMessage());
		}
	}

	// ---------------- TIERED tier-status helpers ----------------

	private static ActionStatus tierApprovedStatus(int tier) {
		return switch (tier) {
			case 1 -> ActionStatus.TIER_1_APPROVED;
			case 2 -> ActionStatus.TIER_2_APPROVED;
			case 3 -> ActionStatus.TIER_3_APPROVED;
			case 4 -> ActionStatus.TIER_4_APPROVED;
			default -> ActionStatus.APPROVED;   // tier 5 = final; reaching it via "approved" means done
		};
	}

	private static ActionStatus tierPartialStatus(int tier) {
		return switch (tier) {
			case 1 -> ActionStatus.TIER_1_PARTIAL;
			case 2 -> ActionStatus.TIER_2_PARTIAL;
			case 3 -> ActionStatus.TIER_3_PARTIAL;
			case 4 -> ActionStatus.TIER_4_PARTIAL;
			case 5 -> ActionStatus.TIER_5_PARTIAL;
			default -> ActionStatus.PENDING;
		};
	}

	// A queued action is still approvable in any non-terminal state. For TIERED this includes the
	// per-tier intermediate states; terminal states (APPROVED / REJECTED / CANCELLED / EXPIRED) are
	// never approvable.
	private static boolean isApprovableStatus(ActionStatus status) {
		return status == ActionStatus.PENDING
				|| status == ActionStatus.PARTIALLY_APPROVED
				|| isTierIntermediateStatus(status);
	}

	private static boolean isTierIntermediateStatus(ActionStatus status) {
		return switch (status) {
			case TIER_1_PARTIAL, TIER_1_APPROVED,
					TIER_2_PARTIAL, TIER_2_APPROVED,
					TIER_3_PARTIAL, TIER_3_APPROVED,
					TIER_4_PARTIAL, TIER_4_APPROVED,
					TIER_5_PARTIAL -> true;
			default -> false;
		};
	}

	// Required approvals for a tier, read from the action's creation-time quorum snapshot so an
	// in-flight action's quorum can't move when back office edits tiers afterwards. Falls back to
	// live config only for legacy actions with no snapshot (defensive — new actions always carry one).
	private int requiredApprovalsFor(QueuedAction queuedAction, int tier) {
		Map<Integer, Integer> snapshot = queuedAction.getTierQuorumSnapshot();
		if (snapshot != null && snapshot.get(tier) != null) {
			return snapshot.get(tier);
		}
		log.warn("Action {} has no quorum snapshot for tier {}; falling back to live tier config",
				queuedAction.getId(), tier);
		return approvalTierService.getRequiredApprovals(queuedAction.getClientId(), tier);
	}
}
