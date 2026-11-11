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
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.TokenService;
import zw.co.innbucks.online.banking.util.ResponseCodes;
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
	public static final String             SELF_SERVICE_INITIATOR_ONLY_ERROR  =
			"Only the user who captured this request can confirm it";

	final               TokenService         tokenService;
	final               ActionService        actionService;
	final               ServiceConfig        serviceConfig;
	final               ParticipantService   participantService;
	final               UserService          userService;
	final               ApprovalTierService  approvalTierService;
	final               SystemSettingService systemSettingService;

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

		// Client-initiated actions must carry the client initiate permission (the UI hides these, but the
		// server must enforce it too — a direct POST would otherwise queue the action unauthorized).
		// Scheduled/system callers (standing-order per-execution emission) run on a job thread with no
		// SecurityContext, so the permission check can never pass — they set systemInitiated to skip it.
		// The flag is only ever set in-process by trusted schedulers, never bound from a request body.
		if (!actionRequest.isSystemInitiated()
				&& (Action.TRANSACTION == actionRequest.getAction()
				|| Action.BATCH_PAYMENT == actionRequest.getAction()
				|| Action.SERVICE_REQUEST == actionRequest.getAction()
				|| Action.SERVICE_REQUEST_BATCH == actionRequest.getAction()
				|| Action.STP_MESSAGE_RESUBMIT == actionRequest.getAction()
				|| Action.STP_MESSAGE_REPAIR == actionRequest.getAction()
				|| Action.STP_MESSAGE_REPROCESS == actionRequest.getAction()
				|| Action.INVOICE_DISCOUNTING == actionRequest.getAction()
				// Without these two the maker gate below never runs for a client change, leaving the
				// URL rules as the only thing standing between any signed-in back office user and
				// capturing one. Every action whose initiate permission is worth checking belongs here.
				|| Action.CLIENT_ONBOARDING == actionRequest.getAction()
				|| Action.CLIENT_MAINTENANCE == actionRequest.getAction()
				// A ZIMRA registration changes which accounts may pay the company's tax, so it answers to
				// the same initiator gate as a transfer — an approve-only user must be refused on a
				// direct POST, and without this line the gate below never runs for it.
				|| Action.ZIMRA_REGISTRATION == actionRequest.getAction()
				// The bank's own tax payment: without this line the maker gate below never runs for it and a
				// transfer-only teller could queue one.
				|| Action.BANK_TAX_PAYMENT == actionRequest.getAction())) {
			// INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION is deliberately NOT listed: nobody initiates it from
			// a request. The service queues it in-process, in the supplier's FINAL approver's session, when
			// that leg completes — and that approver need not hold INITIATE_TRANSACTION (an approve-only
			// signatory is the common case). The service marks it systemInitiated for the same reason.

			boolean isClientInitiator = WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT))
					&& WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION));

			boolean isBackOfficeInitiator = hasBackOfficeInitiatePermission(actionRequest.getAction());

			if (!isClientInitiator && !isBackOfficeInitiator) {
				return ActionResponseDto.builder()
						.responseCode(ResponseCodes.FORBIDDEN)
						.responseDescription("User unauthorized for requested action")
						.build();
			}
		}

		//validate queued action
		validateQueuedAction(actionRequest);

		var participantOptional = participantService.get(actionRequest.getClientId());

		if (participantOptional.isEmpty()) {
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Invalid client id provided")
					.build();
		}

		if (Action.AUTH != actionRequest.getAction()) {
			/* this is needed in case the client auth type or two-factor auth changes,
			/ the action can still be proceed with the auth flow that was there when it was created
			 */
			actionRequest.setAuthType(participantOptional.get().getAuthType());
			actionRequest.setTwoFactorAuthEnabled(participantOptional.get().isTwoFactorAuthEnabled());

			// Self-service actions are decided by the person who captured them, with an OTP if the
			// participant runs 2FA, and never by a second signatory: the business decided a corporate's
			// own tax-account nomination is not a payment and must not wait on its approvers. Forced
			// HERE, before the TIERED block, or a TIERED corporate would still be routed through its
			// tiers. 2FA deliberately still follows the participant.
			if (isSelfServiceAction(actionRequest.getAction())) {
				actionRequest.setAuthType(AuthType.SIMPLE);
			}

			// TIERED authority routing. If the caller passed amount + currency (amount-bearing
			// actions — Transaction, Batch, CashInstruction, Standing-Order setup and execution),
			// compute the required authority level here so callers don't need to know about
			// ApprovalTierService. Actions with no monetary amount — add beneficiary,
			// add/remove account — default to level 1 instead.
			if (AuthType.TIERED == actionRequest.getAuthType()) {
				// Load the tiers once and reuse for both routing and the quorum snapshot below.
				var tiers = approvalTierService.getTiers(actionRequest.getClientId());
				if (actionRequest.getRequiredTier() == null) {
					if (amount != null && currency != null) {
						try {
							int tier = approvalTierService.determineRequiredTier(tiers, amount, currency);
							actionRequest.setRequiredTier(tier);
						} catch (ValidationException e) {
							// Tier-routing failures (no tiers configured, currency not covered,
							// amount above the top tier's ceiling) MUST surface as a failure
							// response: a checked exception escaping here COMMITS (jakarta
							// @Transactional) and the caller's already-saved resource would be
							// left as an unapprovable orphan with no queued action. Callers
							// handle non-"00" by erroring/cancelling their resource.
							return ActionResponseDto.builder()
									.responseCode(ResponseCodes.INVALID_REQUEST)
									.responseDescription(e.getMessage())
									.build();
						}
					} else if (isAmountLessAction(actionRequest.getAction())) {
						actionRequest.setRequiredTier(1);
					} else {
						return ActionResponseDto.builder()
								.responseCode(ResponseCodes.INVALID_REQUEST)
								.responseDescription("Approval tier could not be determined for this action")
								.build();
					}
				}
				// Snapshot the required-approval counts now. Completion reads the quorum from
				// this snapshot, never live tier config, so a later back-office edit can't change
				// (or auto-complete) an action already in flight — point-in-time policy binding.
				actionRequest.setTierQuorumSnapshot(approvalTierService.captureQuorumSnapshot(
						tiers, actionRequest.getRequiredTier()));
			}
		}

		// Stamp the initiator's department on the action so approval segregation can match an
		// approver to it without re-loading the initiator. Null for client initiators and back
		// office staff with no department. Stamped centrally here because every queued action —
		// whatever its builder — is persisted through this one path.
		actionRequest.setGroupId(WebUtil.getGroupId());

		//save action
		actionRequest = actionService.post(actionRequest);

		//returned queued action response
		return ActionResponseDto.builder()
				.action(actionRequest.getAction())
				.actionId(actionRequest.getId())
				.resourceId(actionRequest.getResourceId())
				.responseCode(ResponseCodes.SUCCESS)
				.responseDescription("Request initiated and now pending authorization")
				.build();
	}

	@Override
	public ActionResponseDto initiateActionApproval(QueuedAction queuedAction) {

		//validate user permission
		boolean isClientApprover = isClientApprover(queuedAction.getAction());
		boolean isBackOfficeApprover = hasBackOfficeApprovePermission(queuedAction.getAction());

		if (!isClientApprover && !isBackOfficeApprover) {
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.FORBIDDEN)
					.responseDescription("User unauthorized for requested action")
					.build();
		}

		if (AuthType.SIMPLE != queuedAction.getAuthType() && isInitiatorActing(queuedAction)) {
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.FORBIDDEN)
					.responseDescription(SAME_INITIATOR_AND_APPROVER_ERROR)
					.build();
		}

		// The inverse rule for a self-service action: ONLY the initiator may confirm it. The guard above
		// never fires for SIMPLE, so without this a colleague holding the initiate permission could be
		// sent the OTP for someone else's nomination and confirm it.
		if (isSelfServiceAction(queuedAction.getAction()) && !isInitiatorActing(queuedAction)) {
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.FORBIDDEN)
					.responseDescription(SELF_SERVICE_INITIATOR_ONLY_ERROR)
					.build();
		}

		// Department segregation — a back office approver may only act on work initiated within
		// their own department. Layered after the approve-permission and maker-checker checks.
		ActionResponseDto segregationError = validateDepartmentSegregation(queuedAction);
		if (segregationError != null) {
			return segregationError;
		}

		// EXTENDED — one approval per user per request (max 2 approvers anyway, but the rule
		// is explicit). TIERED extends this to one approval per user across ALL tiers, so a
		// Director who approves at Tier 1 cannot also stand in as a Tier 2 approver.
		if (AuthType.EXTENDED == queuedAction.getAuthType()
				|| AuthType.TIERED == queuedAction.getAuthType()) {
			Optional<QueuedActionEvent> prior = findUserPriorEvent(queuedAction);
			if (prior.isPresent()) {
				return ActionResponseDto.builder()
						.responseCode(ResponseCodes.FORBIDDEN)
						.responseDescription(String.format("The user has already %s this request",
								prior.get().getStatus().toString().toLowerCase()))
						.build();
			}
		}

		// TIERED eligibility: the user's authority level must be AT OR ABOVE the action's
		// required level (a senior approver's signature covers any lower level's requirement).
		// Re-checked at authorize time because level membership can change between token issue
		// and submit. Back-office approved actions (account add/remove) are exempt — BO staff
		// hold no client authority level.
		if (AuthType.TIERED == queuedAction.getAuthType()
				&& !isBackOfficeApprovedAction(queuedAction.getAction())
				&& !approvalTierService.isEligibleApprover(
						queuedAction.getClientId(), WebUtil.getUserId(),
						queuedAction.getRequiredTier())) {
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.FORBIDDEN)
					.responseDescription("This request needs approvers with a higher approval level")
					.build();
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
				.responseCode(ResponseCodes.SUCCESS)
				.responseDescription("Request initiated and now pending authorization")
				.build();
	}

	@Override
	public ActionResponseDto authorizeAction(ActionApprovalRequest request, QueuedAction queuedAction) {

		// Serialize concurrent approvals of the SAME action: lockForApproval takes a pessimistic
		// row lock AND refreshes the entity from committed state (a plain locking query returns
		// the already-managed stale instance when the caller pre-loaded the action — JPA acquires
		// the lock without re-reading). The second of two racing approvers therefore waits, then
		// decides on what the first committed — no double-advance, no opaque @Version failure.
		// Fall back to the passed instance if the lock fetch finds nothing (defensive).
		QueuedAction passedAction = queuedAction;
		queuedAction = actionService.lockForApproval(passedAction.getId()).orElse(passedAction);
		// isResourceEntry is a @Transient flag the caller sets (batch-entry approvals); the locked
		// re-read wouldn't carry it, so preserve it on the instance we now work with.
		queuedAction.setResourceEntry(passedAction.isResourceEntry());

		//validate if queued action is still valid. Resource-entry (per-instruction) actions and
		// everything else are approvable in any non-terminal state (PENDING or PARTIALLY_APPROVED —
		// a TIERED quorum mid-fill, or an EXTENDED batch awaiting its second approver, rests in the
		// latter). Gating resource entries to PENDING-only silently broke the FINALIZING EXTENDED
		// approver: after the first approval the parent batch action rests at PARTIALLY_APPROVED while
		// the child instructions stay INITIATED, so the per-instruction "Reject Instruction" button
		// (gated on the child status) rendered but the reject POST failed. Resource-entry actions are
		// rejection-only (the approve endpoints never set a resourceEntryId), persist no event and never
		// mutate the parent state, so admitting them at PARTIALLY_APPROVED cannot advance the quorum.
		boolean resourceEntry = Objects.nonNull(request.getResourceEntryId());
		boolean approvable = isApprovableStatus(queuedAction.getStatus());
		if (!approvable) {
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription(String.format("Operation not allowed, requested is already: %s",
							queuedAction.getStatus()))
					.build();
		}

		// Entry-level (resourceEntryId) decisions are REJECTION-ONLY for EVERY auth type. A resource-entry
		// approval deliberately persists no event (entries must not mutate parent action state), but the
		// approve branch below would still flip the parent action APPROVED and dispatch that one child —
		// orphaning the rest and leaving the batch permanently unapprovable. Only TIERED refused this
		// before; refuse it centrally, up front, for BASIC/EXTENDED/SIMPLE too, before any state mutation.
		// (Per-entry REJECT stays valid for non-TIERED; TIERED refuses entry reject too, in its block below.)
		if (resourceEntry && ApprovalStatus.APPROVED == request.getStatus()) {
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Individual entries can only be rejected, not approved — "
							+ "approve the whole batch")
					.build();
		}

		//check whether user has permissions to action
		boolean isClientApprover = isClientApprover(queuedAction.getAction());
		boolean isBackOfficeApprover = hasBackOfficeApprovePermission(queuedAction.getAction());

		switch (queuedAction.getAction()) {
			case AUTH -> {
				// all users should be able to process auth action
			}
			case TRANSACTION, BATCH_PAYMENT, SERVICE_REQUEST, SERVICE_REQUEST_BATCH, ADD_BENEFICIARY, STANDING_ORDER,
					STP_MESSAGE_RESUBMIT, STP_MESSAGE_REPAIR, STP_MESSAGE_REPROCESS, INVOICE_DISCOUNTING -> {
				if (!isClientApprover && !isBackOfficeApprover) {
					return ActionResponseDto.builder()
							.responseCode(ResponseCodes.FORBIDDEN)
							.responseDescription("User unauthorized for requested action")
							.build();
				}
			}
			case ADD_CLIENT_ACCOUNT, REMOVE_CLIENT_ACCOUNT -> {
				if (!WebUtil.hasPermission(String.valueOf(SystemPermission.CORPORATE_ACCOUNTS_MANAGE)) &&
						!WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_ADMIN))) {
					return ActionResponseDto.builder()
							.responseCode(ResponseCodes.FORBIDDEN)
							.responseDescription("User unauthorized for requested action")
							.build();
				}
			}
			// The debtor's own users only — its transaction approvers or a CONFIRM_INVOICE holder
			// (isClientApprover). No back office arm: the bank has its own review leg after this one,
			// and a bank officer confirming on the anchor's behalf would collapse the two.
			case INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION -> {
				if (!isClientApprover) {
					return ActionResponseDto.builder()
							.responseCode(ResponseCodes.FORBIDDEN)
							.responseDescription("User unauthorized for requested action")
							.build();
				}
			}
			// Back office only, and deliberately NOT folded in with the arm above: a client approver's
			// authority over their own company's payments says nothing about whether they may approve
			// the BANK changing that company's users, mandates or details.
			case CLIENT_ONBOARDING, CLIENT_MAINTENANCE -> {
				if (!isBackOfficeApprover) {
					return ActionResponseDto.builder()
							.responseCode(ResponseCodes.FORBIDDEN)
							.responseDescription("User unauthorized for requested action")
							.build();
				}
			}
			// Self-service: decided by its INITIATOR and nobody else, client or bank. For a corporate that
			// is the user holding the client initiate permission (isClientApprover is initiate-based for
			// it); for the bank's own registration it is the holder of the bank-tax initiate permission.
			// Never the company's approvers, a colleague with the same permission, or a second officer.
			// Kept out of the TRANSACTION arm above, which admits anyone holding an approve permission.
			case ZIMRA_REGISTRATION -> {
				boolean mayDecide = isClientApprover || isBackOfficeApprover;
				if (!mayDecide || !isInitiatorActing(queuedAction)) {
					return ActionResponseDto.builder()
							.responseCode(ResponseCodes.FORBIDDEN)
							.responseDescription(mayDecide
									? SELF_SERVICE_INITIATOR_ONLY_ERROR
									: "User unauthorized for requested action")
							.build();
				}
			}
			// Back office only, on its own permission. Not folded into the TRANSACTION arm: that one
			// admits client approvers, and a corporate's approver has no say over the bank's tax.
			case BANK_TAX_PAYMENT -> {
				if (!isBackOfficeApprover) {
					return ActionResponseDto.builder()
							.responseCode(ResponseCodes.FORBIDDEN)
							.responseDescription("User unauthorized for requested action")
							.build();
				}
			}
			default -> {
				return ActionResponseDto.builder()
						.responseCode(ResponseCodes.FORBIDDEN)
						.responseDescription("User unauthorized for requested action")
						.build();
			}
		}

		// Defensive: same user cannot act twice. initiateActionApproval already enforces this
		// for EXTENDED / TIERED, but the safety net here covers all auth types + race conditions.
		Optional<QueuedActionEvent> prior = findUserPriorEvent(queuedAction);
		if (prior.isPresent()) {
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription(String.format("The user has already %s this request",
							prior.get().getStatus().toString().toLowerCase()))
					.build();
		}

		// Department segregation — re-checked here (not only at initiateActionApproval) and placed
		// BEFORE any approval event is persisted: under jakarta @Transactional an early return after
		// a flushed event would leave a refused-but-counted event poisoning the quorum.
		ActionResponseDto segregationError = validateDepartmentSegregation(queuedAction);
		if (segregationError != null) {
			return segregationError;
		}

		// TIERED — re-check eligibility at submit time. Level membership may have changed
		// between initiateActionApproval (token issue) and now; a stale token alone does not
		// justify approval.
		if (AuthType.TIERED == queuedAction.getAuthType()) {
			// Individual batch-entry approvals are not supported under TIERED: entry approvals
			// deliberately persist no event (entries must not mutate parent action state), but
			// threshold completion is event-count-based — an entry could never reach the quorum
			// and the statuses it computed would corrupt the batch-level approval.
			if (resourceEntry) {
				return ActionResponseDto.builder()
						.responseCode(ResponseCodes.INVALID_REQUEST)
						.responseDescription("Individual entry approval is not available under "
								+ "tiered approval — approve or reject the whole batch")
						.build();
			}

			// Authority threshold: the user's level must be at or above the action's required
			// level — a senior approver's signature covers any lower level's requirement.
			// Authority levels apply to CLIENT approvers only. Account add/remove actions are
			// approved by back-office system support, who hold no client level — gating them
			// would make those actions permanently unapprovable. Their permission check
			// happened above; they count toward the quorum like any approval.
			boolean eligibleAtSubmit = isBackOfficeApprovedAction(queuedAction.getAction())
					|| approvalTierService.isEligibleApprover(
							queuedAction.getClientId(), WebUtil.getUserId(),
							queuedAction.getRequiredTier());
			if (!eligibleAtSubmit) {
				return ActionResponseDto.builder()
						.responseCode(ResponseCodes.FORBIDDEN)
						.responseDescription("This request needs approvers with a higher approval level")
						.build();
			}
		}

		// Maker-checker refusal and 2FA verification run for EVERY auth type BEFORE the approval
		// event is persisted below. The event is persisted (status APPROVED) ahead of the dispatch,
		// and a checked ValidationException (a bad 2FA token) COMMITS rather than rolls back under
		// jakarta @Transactional — so a gate that fails AFTER the event is flushed leaves an
		// APPROVED/state=null "poison" event that never completes yet still shows as approved and
		// blocks the quorum. Verifying here, before persistence, makes a refused attempt leave no
		// trace. (Previously only TIERED gated pre-persist; EXTENDED/BASIC/SIMPLE verified inside
		// their process methods AFTER persistence and so could leave poison events.)

		// Initiator may not approve their own request — maker MUST differ from checker. SIMPLE and
		// AUTH actions are self-service (no second party) and are deliberately exempt.
		boolean makerCheckerEnforced = Action.AUTH != queuedAction.getAction()
				&& (AuthType.BASIC == queuedAction.getAuthType()
					|| AuthType.EXTENDED == queuedAction.getAuthType()
					|| AuthType.TIERED == queuedAction.getAuthType());
		if (makerCheckerEnforced && isInitiatorActing(queuedAction)) {
			log.warn("Initiator {} attempted to {} own action {}",
					WebUtil.getUserId(), request.getStatus(), queuedAction.getId());
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.FORBIDDEN)
					.responseDescription(SAME_INITIATOR_AND_APPROVER_ERROR)
					.build();
		}
		if (ApprovalStatus.APPROVED == request.getStatus() && queuedAction.isTwoFactorAuthEnabled()) {
			tokenService.verifyAndValidateActionToken(request);
		}

		// Factory stamps the per-event audit fields (ipAddress, userAgent) and tierLevel in
		// one place — every approval path uses it, so we don't drift across SIMPLE/BASIC/EXTENDED/TIERED.
		QueuedActionEvent queuedActionEvent = buildApprovalEvent(request, queuedAction);

		//resource entry approval do not affect queued action state so do not save
		if (!queuedAction.isResourceEntry()) {
			// Persist the event FIRST so it is managed before the parent save's em.merge runs.
			// Merging a parent whose collection holds a TRANSIENT child persists a COPY of that
			// child — every later mutation here (COMPLETED state, response description) would
			// land on an unmanaged orphan and silently never flush, so a 1-of-1 quorum read
			// 0 completed approvals and stuck on PARTIALLY_APPROVED.
			actionService.persistEvent(queuedActionEvent);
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
					.responseCode(ResponseCodes.FORBIDDEN)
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
				.responseCode(ResponseCodes.SUCCESS)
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

			// 2FA was verified before this event was persisted (authorizeAction's pre-persist gate).
			queuedAction.setStatus(ActionStatus.APPROVED);
			queuedActionEvent.setResponseDescription(REQUEST_APPROVED_MESSAGE);
			response.setResponseCode(ResponseCodes.SUCCESS);
			response.setResponseDescription(REQUEST_APPROVED_MESSAGE);
		} else {
			//resource entry approval do not affect queued action state so do not update
			if (!queuedAction.isResourceEntry()) {
				queuedAction.setStatus(ActionStatus.REJECTED);
			}

			queuedActionEvent.setResponseDescription(REQUEST_REJECTED_MESSAGE);
			response.setResponseCode(ResponseCodes.REJECTED);
			response.setResponseDescription(REQUEST_REJECTED_MESSAGE);
		}

		queuedActionEvent.setState(ApprovalState.COMPLETED);
		actionService.put(queuedAction);

		return response;
	}

	private ActionResponseDto processBasicApproval(ActionApprovalRequest request,
	                                               QueuedAction queuedAction,
	                                               QueuedActionEvent queuedActionEvent) {
		// Initiator refusal + 2FA were enforced by authorizeAction's pre-persist gate; a single
		// approver beyond that is identical to SIMPLE completion.
		return processSimpleApproval(request, queuedAction, queuedActionEvent);
	}

	private ActionResponseDto processExtendedApproval(ActionApprovalRequest request, QueuedAction queuedAction,
	                                                  QueuedActionEvent queuedActionEvent) {

		var response = ActionResponseDto.builder().build();

		// Initiator refusal + 2FA were enforced by authorizeAction's pre-persist gate; by here the
		// event is legitimate and only the approve/reject state transition remains.
		if (ApprovalStatus.APPROVED == request.getStatus()) {

			// A prior approval only counts if it COMPLETED the full gate sequence — a persisted-but-
			// unverified event (state null/FAILED) never satisfies the second approver, the same
			// invariant TIERED enforces via countCompletedApprovals().
			var isPartiallyApproved = queuedAction.getActionEvents()
					.stream().anyMatch(event -> !WebUtil.getUserId().equalsIgnoreCase(event.getCreatedBy()) &&
							ApprovalStatus.APPROVED == event.getStatus() &&
							ApprovalState.COMPLETED == event.getState());

			if (isPartiallyApproved) {
				queuedAction.setStatus(ActionStatus.APPROVED);
				queuedActionEvent.setResponseDescription(REQUEST_APPROVED_MESSAGE);
				response.setResponseCode(ResponseCodes.SUCCESS);
				response.setResponseDescription(REQUEST_APPROVED_MESSAGE);
			} else {
				queuedAction.setStatus(ActionStatus.PARTIALLY_APPROVED);
				queuedActionEvent.setResponseDescription(REQUEST_PARTIALLY_APPROVED_MESSAGE);
				response.setResponseCode(ResponseCodes.PARTIALLY_APPROVED);
				response.setResponseDescription(REQUEST_PARTIALLY_APPROVED_MESSAGE);
			}
		} else {

			//resource entry approval do not affect queued action state so do not update
			if (!queuedAction.isResourceEntry()) {
				queuedAction.setStatus(ActionStatus.REJECTED);
			}

			queuedActionEvent.setResponseDescription(REQUEST_REJECTED_MESSAGE);
			response.setResponseCode(ResponseCodes.REJECTED);
			response.setResponseDescription(REQUEST_REJECTED_MESSAGE);
		}

		queuedActionEvent.setState(ApprovalState.COMPLETED);
		actionService.put(queuedAction);
		return response;
	}

	private ActionResponseDto processTieredApproval(ActionApprovalRequest request,
	                                                QueuedAction queuedAction,
	                                                QueuedActionEvent queuedActionEvent) {

		// Initiator refusal, authority-level eligibility and 2FA were all enforced by
		// authorizeAction BEFORE the approval event was persisted — by the time we are
		// dispatched here the event is legitimate. Do NOT add gates that can fail below this
		// point: the event is already flushed, and a refused-but-persisted APPROVED event
		// would poison the quorum.
		var response = ActionResponseDto.builder().build();

		if (ApprovalStatus.APPROVED == request.getStatus()) {
			// Mark the event completed before counting so quorum logic holds one invariant:
			// only COMPLETED approval events count. A stored APPROVED event that never finished
			// the gate sequence (state null/FAILED) must never satisfy the quorum.
			queuedActionEvent.setState(ApprovalState.COMPLETED);

			// Authority-threshold completion: ONE qualifying pool, ONE quorum. The action needs
			// its required level's quorum of distinct approvers at or above that level (one vote
			// per user + level eligibility are enforced before the event persists, so counting
			// completed approval events is counting qualified, distinct approvers).
			long approvals = queuedAction.countCompletedApprovals();
			int required = requiredApprovalsFor(queuedAction);

			if (approvals >= required) {
				queuedAction.setStatus(ActionStatus.APPROVED);
				queuedActionEvent.setResponseDescription(REQUEST_APPROVED_MESSAGE);
				response.setResponseCode(ResponseCodes.SUCCESS);
				response.setResponseDescription(REQUEST_APPROVED_MESSAGE);
			} else {
				queuedAction.setStatus(ActionStatus.PARTIALLY_APPROVED);
				queuedActionEvent.setResponseDescription(REQUEST_PARTIALLY_APPROVED_MESSAGE);
				response.setResponseCode(ResponseCodes.PARTIALLY_APPROVED);
				response.setResponseDescription(REQUEST_PARTIALLY_APPROVED_MESSAGE);
			}
		} else {
			// Rejection is terminal — matches existing EXTENDED behaviour. (Resource entries
			// never reach this method; they are refused in the authorizeAction TIERED gate.)
			queuedAction.setStatus(ActionStatus.REJECTED);
			queuedActionEvent.setResponseDescription(REQUEST_REJECTED_MESSAGE);
			response.setResponseCode(ResponseCodes.REJECTED);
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

		if (pendingQueuedActions.size() >= systemSettingService.getMaxUserPendingActions()) {
			throw new ValidationException("You have reached the limit for pending requests awaiting approval or " +
					"cancellation. Please review your requests or contact support for assistance.");
		}
	}

	// ---------------- shared helpers (refactor — was duplicated inline) ----------------

	/**
	 * A client user's authority to decide {@code action}. Every client-side action is decided under
	 * APPROVE_TRANSACTION. The debtor's confirmation of a supplier's invoice is decided by the
	 * company's transaction approvers too (the business's ask: whoever can authorise a payment can
	 * confirm an invoice) OR by a holder of CONFIRM_INVOICE — the narrower grant for a user who
	 * vouches for invoices without authority over the company's own payments. ROLE_CLIENT is the base
	 * membership and is always required alongside.
	 */
	private static boolean isClientApprover(Action action) {

		if (!WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT))) {
			return false;
		}
		var approver = WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION));
		if (Action.INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION == action) {
			return approver || WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT_CONFIRM_INVOICE));
		}
		// A self-service action is confirmed by the person who captured it, and capture needs INITIATE —
		// so INITIATE is the deciding authority too. initiateActionApproval runs this BEFORE it mints the
		// OTP, so under the default rule an initiate-only user's nomination would die at "request code".
		if (isSelfServiceAction(action)) {
			return WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION));
		}
		return approver;
	}

	/**
	 * Actions a client user completes on their own: forced to SIMPLE at initiation, confirmed only by
	 * their initiator (with the participant's OTP when 2FA is on), and never routed to the company's
	 * approvers. A new self-service action is one entry here — every engine site reads this.
	 */
	private static boolean isSelfServiceAction(Action action) {
		return action == Action.ZIMRA_REGISTRATION;
	}

	// Back office authority over the maker-checker actions, by granular permission.
	// Teller/operations stream segregation was deliberately dropped with the role model —
	// any holder of the action's approve permission may decide, still subject to
	// maker≠checker and 2FA. Team-scoped approval is a planned follow-up feature.
	private static boolean hasBackOfficeInitiatePermission(Action action) {

		return holdsOrIsAdmin(backOfficeInitiatePermission(action));
	}

	private static boolean hasBackOfficeApprovePermission(Action action) {

		return holdsOrIsAdmin(backOfficeApprovePermission(action));
	}

	// The two maps, apart from the "does the caller hold it" question, so a test can pin that the
	// screens' own map (BackOfficeTransactionKind) names the same permission the engine enforces.
	static SystemPermission backOfficeInitiatePermission(Action action) {

		return switch (action) {
			case TRANSACTION -> SystemPermission.TRANSFER_INITIATE;
			case BATCH_PAYMENT -> SystemPermission.BATCH_INITIATE;
			case STP_MESSAGE_RESUBMIT -> SystemPermission.STP_MESSAGE_RESUBMIT_INITIATE;
			case STP_MESSAGE_REPAIR -> SystemPermission.STP_MESSAGE_REPAIR_INITIATE;
			case STP_MESSAGE_REPROCESS -> SystemPermission.STP_MESSAGE_REPROCESS_INITIATE;
			case CLIENT_ONBOARDING -> SystemPermission.ONBOARDING_INITIATE;
			case CLIENT_MAINTENANCE -> SystemPermission.CLIENT_MAINTAIN_INITIATE;
			case ZIMRA_REGISTRATION, BANK_TAX_PAYMENT -> SystemPermission.ZIMRA_TAX_PAY_INITIATE;
			default -> null;
		};
	}

	static SystemPermission backOfficeApprovePermission(Action action) {

		return switch (action) {
			case TRANSACTION -> SystemPermission.TRANSFER_APPROVE;
			case BATCH_PAYMENT -> SystemPermission.BATCH_APPROVE;
			case STP_MESSAGE_RESUBMIT -> SystemPermission.STP_MESSAGE_RESUBMIT_APPROVE;
			case STP_MESSAGE_REPAIR -> SystemPermission.STP_MESSAGE_REPAIR_APPROVE;
			case STP_MESSAGE_REPROCESS -> SystemPermission.STP_MESSAGE_REPROCESS_APPROVE;
			case CLIENT_ONBOARDING -> SystemPermission.ONBOARDING_APPROVE;
			case CLIENT_MAINTENANCE -> SystemPermission.CLIENT_MAINTAIN_APPROVE;
			// Self-service: the person who captured the bank's registration confirms it, so the capture
			// authority is the deciding one too (the client side says the same in isClientApprover).
			case ZIMRA_REGISTRATION -> SystemPermission.ZIMRA_TAX_PAY_INITIATE;
			case BANK_TAX_PAYMENT -> SystemPermission.ZIMRA_TAX_PAY_APPROVE;
			default -> null;
		};
	}

	/**
	 * The action's own permission, or ROLE_ADMIN as the house break-glass.
	 *
	 * <p>ROLE_ADMIN rides EVERY back-office matcher in {@code SecurityConfig} and is honoured by
	 * authorizeAction's own ADD_CLIENT_ACCOUNT arm, so a service gate that ignored it would admit
	 * an admin at the URL and then refuse them a layer later with a bare "User unauthorized for
	 * requested action" — after the form is filled in and, for a resubmit, after the reason is
	 * typed. The two gates must say the same thing.
	 *
	 * <p>This widens who may act, never the maker-checker rule itself: {@code isInitiatorActing}
	 * still refuses an admin approving their OWN request, department segregation still applies,
	 * and a TIERED client action still needs tier eligibility.
	 *
	 * <p>A null permission means the action has no back-office route at all — never admin-openable.
	 */
	private static boolean holdsOrIsAdmin(SystemPermission permission) {

		return permission != null
				&& (WebUtil.hasPermission(String.valueOf(permission))
					|| WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_ADMIN)));
	}

	// Department segregation: a back office approver may only act on work initiated within their
	// own department. Returns a FORBIDDEN response when blocked, or null to allow.
	//
	//   blocked iff  segregation enabled
	//                AND caller approves via a back office approve permission (client approval and
	//                    non-maker-checker actions are never department-scoped — hasBackOffice...
	//                    matches only the back-office-raised actions: TRANSACTION, BATCH_PAYMENT,
	//                    the three STP verbs and the two client change-request actions)
	//                AND both initiator and approver carry a department
	//                AND those departments differ
	//
	// The both-must-have-a-department rule is the break-glass: admin and system support carry no
	// department and approve across all of them, and a gradual rollout where some users are not yet
	// assigned still works. The kill-switch covers the emergency where cross-team approval is needed
	// without unassigning everyone. The action's groupId was stamped with the initiator's department
	// at initiation, so no initiator re-load is needed here.
	private ActionResponseDto validateDepartmentSegregation(QueuedAction queuedAction) {

		if (!systemSettingService.isDepartmentSegregationEnabled()) {
			return null;
		}
		if (!hasBackOfficeApprovePermission(queuedAction.getAction())) {
			return null;
		}

		String initiatorGroupId = queuedAction.getGroupId();
		String approverGroupId = WebUtil.getGroupId();
		if (initiatorGroupId == null || approverGroupId == null) {
			return null;
		}
		if (!initiatorGroupId.equals(approverGroupId)) {
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.FORBIDDEN)
					.responseDescription("You can only approve requests initiated within your department")
					.build();
		}
		return null;
	}


	// Actions with no monetary amount default to Tier 1 under TIERED. STANDING_ORDER is NOT
	// amount-less — setup is tiered by the order's per-run amount (it can be the only approval
	// the order ever gets when per-execution approval is off); executions are submitted as
	// TRANSACTION with the execution amount. CASH_INSTRUCTION's caller likewise passes
	// amount + currency, so the standard tier-by-amount resolution applies to both.
	// The onboarding/maintenance change requests carry no amount at all — onboarding a client is not
	// a payment — so without them here a TIERED back office participant would refuse every submit
	// with "Approval tier could not be determined".
	// ZIMRA_REGISTRATION is forced to SIMPLE before tier routing, so this entry is a belt: the day the
	// forcing is removed, a TIERED corporate still resolves a tier instead of refusing every nomination.
	private static boolean isAmountLessAction(Action action) {
		return action == Action.ADD_BENEFICIARY
				|| action == Action.ADD_CLIENT_ACCOUNT
				|| action == Action.REMOVE_CLIENT_ACCOUNT
				|| action == Action.CLIENT_ONBOARDING
				|| action == Action.CLIENT_MAINTENANCE
				|| action == Action.ZIMRA_REGISTRATION;
	}

	private static boolean isInitiatorActing(QueuedAction queuedAction) {
		return queuedAction.getCreatedBy() != null
				&& queuedAction.getCreatedBy().equalsIgnoreCase(WebUtil.getUserId());
	}

	// Actions approved by back-office staff (never client tier members) rather than client
	// approvers. Exempt from tier-membership eligibility; their approvals count toward the
	// required tier's quorum. Without STP_MESSAGE_RESUBMIT here, a BO participant ever set to TIERED
	// would leave STP resends permanently unapprovable — BO staff hold no client tier seat.
	private static boolean isBackOfficeApprovedAction(Action action) {
		return action == Action.ADD_CLIENT_ACCOUNT || action == Action.REMOVE_CLIENT_ACCOUNT
				|| action == Action.STP_MESSAGE_RESUBMIT || action == Action.STP_MESSAGE_REPAIR
				|| action == Action.STP_MESSAGE_REPROCESS
				|| action == Action.CLIENT_ONBOARDING || action == Action.CLIENT_MAINTENANCE
				|| action == Action.BANK_TAX_PAYMENT;
	}

	// Look up the current user's prior FINALISED decision on this action. Used for the "user has
	// already approved / rejected" rule — EXTENDED check at initiateActionApproval, the post-event
	// guard in authorizeAction, and the one-approval-per-user-across-tiers rule for TIERED.
	//
	// Only COMPLETED events count as a prior decision — the SAME invariant the quorum uses
	// (countCompletedApprovals). An event is persisted BEFORE its approval gate finishes, so an
	// interrupted attempt can leave an APPROVED/state=null "poison" event behind: a bad 2FA token
	// throws a checked ValidationException that COMMITS (jakarta @Transactional) rather than rolls
	// back, and pre-fix merge-orphan saves committed the event without its later COMPLETED stamp.
	// Treating such an event as a prior decision permanently locks the user out of retrying — and
	// since poison events also don't count toward the quorum, the request can never reach its
	// required approvals and stays PARTIALLY_APPROVED forever. An interrupted attempt is not a
	// decision: let the user try again.
	private static Optional<QueuedActionEvent> findUserPriorEvent(QueuedAction queuedAction) {
		// Delegates to the single COMPLETED-only rule on the entity so the engine, the tier UI
		// context and the per-member badge cannot drift apart (the 1.1.1 lockout invariant).
		return queuedAction.findCompletedDecisionBy(WebUtil.getUserId());
	}

	// Factory for QueuedActionEvent — single place that audit (ip address, user agent) and
	// authority-level stamps land. Every approval path uses this so we don't drift across the
	// four processXxxApproval methods.
	private QueuedActionEvent buildApprovalEvent(ActionApprovalRequest request,
	                                             QueuedAction queuedAction) {
		Integer tierLevel = null;
		if (AuthType.TIERED == queuedAction.getAuthType()) {
			// Informational stamp: the approver's own authority level (null for back-office
			// staff approving account add/remove — they hold no client level). Completion does
			// NOT read this — eligibility was enforced before the event persists, so every
			// recorded approval already qualifies.
			tierLevel = approvalTierService.authorityLevelOf(
					queuedAction.getClientId(), WebUtil.getUserId());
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

	// A queued action is still approvable in any non-terminal state; terminal states
	// (APPROVED / REJECTED / CANCELLED / EXPIRED) are never approvable.
	private static boolean isApprovableStatus(ActionStatus status) {
		return status == ActionStatus.PENDING
				|| status == ActionStatus.PARTIALLY_APPROVED;
	}

	// The required level's quorum, read from the action's creation-time snapshot so an in-flight
	// action's quorum can't move when back office edits levels afterwards. Falls back to live
	// config (fail-closed) only for actions with no snapshot — defensive; new actions always carry one.
	private int requiredApprovalsFor(QueuedAction queuedAction) {
		Integer level = queuedAction.getRequiredTier();
		if (level == null) {
			// Fail loud + roll back: a TIERED action without a required level cannot decide
			// its quorum, and the approval event has already been persisted by this point.
			throw new IllegalStateException(String.format(
					"TIERED action %s has no required authority level — refusing to approve",
					queuedAction.getId()));
		}
		Map<Integer, Integer> snapshot = queuedAction.getTierQuorumSnapshot();
		if (snapshot != null && snapshot.get(level) != null) {
			return snapshot.get(level);
		}
		log.warn("Action {} has no quorum snapshot for level {}; falling back to live tier config",
				queuedAction.getId(), level);
		return approvalTierService.getRequiredApprovals(queuedAction.getClientId(), level);
	}
}
