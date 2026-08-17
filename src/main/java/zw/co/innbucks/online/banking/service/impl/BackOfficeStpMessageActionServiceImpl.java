package zw.co.innbucks.online.banking.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.dto.trustlink.SwiftMessageActionRequestDto;
import zw.co.innbucks.core.dto.trustlink.SwiftMessageDetailDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.core.rest.client.TrustlinkClient;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.enums.StpMessageActionStatus;
import zw.co.innbucks.online.banking.domain.enums.StpMessageActionType;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.StpMessageActionRequest;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.repository.StpMessageActionRequestRepository;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.BackOfficeStpMessageActionService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.util.ResponseCodes;
import zw.co.innbucks.online.banking.util.ServiceUtils;
import zw.co.innbucks.online.banking.util.WebUtil;
import zw.co.innbucks.online.banking.config.ServiceConfig;

import zw.co.innbucks.online.banking.domain.dto.StpMessageActionDto;
import zw.co.innbucks.online.banking.domain.dto.StpMessagesSummaryDto;
import java.time.LocalDate;
import java.util.function.Supplier;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The LOCAL half of STP message maker-checker: raise the request, run it through the standard
 * {@code QueuedAction} approval machinery, and only instruct trustlink once a checker approves.
 * The message itself never leaves trustlink — this service holds the reason, the display
 * snapshots and the outcome of the upstream call.
 */
@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class BackOfficeStpMessageActionServiceImpl extends AbstractJpaCrudService<StpMessageActionRequest>
		implements BackOfficeStpMessageActionService {

	static final String AUDIT_RESOURCE_TYPE = "StpMessageActionRequest";

	/** Mirrors trustlink's own eligibility rule so the maker gets the refusal instantly, not post-approval. */
	private static final Set<String> RESUBMITABLE_STATUSES = Set.of("SUBMITTED", "FAILED", "ERROR");

	/**
	 * What "failed" means on the Failed inbound work-queue tile. Sent verbatim as the search's
	 * comma-separated status filter, and the same string the messages page's tile preset selects —
	 * a tile whose count and click-through disagree is worse than no tile. ERROR belongs here: it is
	 * resubmit-eligible, so it is precisely the work the tile exists to surface. INBOUND only, on
	 * purpose: the outbound path never writes either status (see {@link #getSummary()}).
	 */
	private static final String FAILED_STATUSES = "FAILED,ERROR";

	/**
	 * The only action states a maker may still withdraw from. Named by EXCLUSION of the decided
	 * states on purpose: a new intermediate approval state should default to cancellable, while
	 * anything already decided (APPROVED, REJECTED, EXPIRED, CANCELLED) stays closed.
	 */
	private static final Set<ActionStatus> CANCELLABLE_ACTION_STATUSES =
			Set.of(ActionStatus.PENDING, ActionStatus.PARTIALLY_APPROVED);

	private static final String UPSTREAM_UNAVAILABLE = "STP messages are unavailable at the moment, please try again later.";
	private static final String MESSAGE_NOT_FOUND    = "That STP message could not be found.";
	private static final String ALREADY_PENDING      = "There is already a pending action on this message — "
			+ "wait for it to be decided or cancelled";

	final StpMessageActionRequestRepository repository;
	final TrustlinkClient                   trustlinkClient;
	final ActionService                     actionService;
	final AuthorizationService              authorizationService;
	final ApprovalDelegator                 approvalDelegator;
	final AuditEventPublisher               auditEventPublisher;
	final NotificationService               notificationService;
	final UserService                       userService;
	final ServiceConfig                     serviceConfig;

	@Override
	public ActionResponseDto requestResubmit(String swiftMessageId, String reason) throws ValidationException {

		if (!StringUtils.hasText(reason)) {
			throw new ValidationException("A reason is required to request a resubmit");
		}
		if (reason.trim().length() > 500) {
			throw new ValidationException("The reason must be 500 characters or fewer");
		}

		// Fail fast on the maker's screen: trustlink re-validates on the approved call, but the
		// maker should learn NOW that the message is not resubmitable, not after a checker approved.
		var message = call("detail " + swiftMessageId, () -> trustlinkClient.getSwiftMessage(swiftMessageId));
		if (!"OUTBOUND".equals(message.getDirection()) || !RESUBMITABLE_STATUSES.contains(message.getStatus())) {
			throw new ValidationException(String.format(
					"Only submitted or failed outbound messages can be resubmitted — this message is %s %s",
					message.getDirection(), message.getStatus()));
		}

		// One in-flight action per message, across ALL action types — two concurrent proposals on
		// the same payment is a coordination problem no checker should have to untangle.
		if (repository.findFirstBySwiftMessageIdAndStatus(swiftMessageId,
				StpMessageActionStatus.PENDING_AUTHORIZATION).isPresent()) {
			throw new ValidationException(ALREADY_PENDING);
		}

		StpMessageActionRequest request;
		try {
			request = post(StpMessageActionRequest.builder()
					.swiftMessageId(swiftMessageId)
					.actionType(StpMessageActionType.RESUBMIT)
					.status(StpMessageActionStatus.PENDING_AUTHORIZATION)
					.paymentReference(message.getPaymentReference())
					.amount(message.getAmount())
					.currency(message.getCurrency() == null ? null : message.getCurrency().name())
					.createdBy(WebUtil.getUserId())
					// Same value the QueuedAction below is built with, read once in the same instant.
					.groupId(WebUtil.getGroupId())
					.reason(reason.trim())
					.build());
		} catch (DataIntegrityViolationException e) {
			// The check above is check-then-insert, so two makers can both pass it. The partial
			// unique index (docs/db/stp-message-action-pending-unique.sql) is what actually makes
			// the duplicate impossible; the loser lands here and gets the same refusal as the
			// maker who simply arrived second.
			log.info("Concurrent resubmit request refused for swift message {}", swiftMessageId);
			throw new ValidationException(ALREADY_PENDING);
		}

		var queuedAction = QueuedAction.builder()
				.action(Action.STP_MESSAGE_RESUBMIT)
				.status(ActionStatus.PENDING)
				.resourceId(request.getId())
				.clientId(WebUtil.getParticipantId())
				.createdBy(WebUtil.getUserId())
				.groupId(WebUtil.getGroupId())
				.build();

		// Amount-aware overload: a TIERED back office participant routes the approval by the
		// MESSAGE's amount; BASIC/EXTENDED participants ignore it.
		var actionResponse = authorizationService.initiateAction(queuedAction, message.getAmount(),
				message.getCurrency());

		if (!ResponseCodes.SUCCESS.equalsIgnoreCase(actionResponse.getResponseCode())) {
			// The request row must not linger as pending when the action was never queued
			// (forbidden, pending-limit, invalid participant, ...).
			request.setStatus(StpMessageActionStatus.REJECTED);
			request.setFailureMessage(actionResponse.getResponseDescription());
			put(request);
			return actionResponse;
		}

		notifyApprovers(request, queuedAction);

		var event = AuditEvent.builder()
				.action(AuditAction.STP_MESSAGE_RESUBMIT_REQUESTED)
				.result(AuditResult.SUCCESS)
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(request.getId())
				.build();
		event.with("swiftMessageId", swiftMessageId);
		event.with("paymentReference", request.getPaymentReference());
		event.with("amount", request.getAmount());
		event.with("currency", request.getCurrency());
		event.with("reason", request.getReason());
		auditEventPublisher.publish(event);

		return ActionResponseDto.builder()
				.resourceId(request.getId())
				.responseCode(ResponseCodes.TRAN_PENDING_AUTHORIZATION)
				.twoFactorAuthEnabled(actionResponse.isTwoFactorAuthEnabled())
				.responseDescription("The resubmit request has been raised and is now pending approval "
						+ "by another user.")
				.build();
	}

	@Override
	public ActionResponseDto initiateApproval(String requestId) throws ValidationException {

		var request = get(requestId)
				.orElseThrow(() -> new ValidationException("Failed to locate the linked request"));

		if (StpMessageActionStatus.PENDING_AUTHORIZATION != request.getStatus()) {
			throw new ValidationException("The request is no longer eligible for approval");
		}

		var queuedAction = actionService.getActionByResource(request.getId(), WebUtil.getParticipantId())
				.orElseThrow(() -> new ValidationException("Failed to locate the linked approval action"));

		return authorizationService.initiateActionApproval(queuedAction);
	}

	// NOT_SUPPORTED for the same reason as transactions: authorizeAction commits the approver's
	// decision in its own short transaction, and the trustlink HTTP call in the approved() hook
	// runs OUTSIDE any transaction — a Feign throw can never mark an enclosing tx rollback-only
	// and vaporise the committed-looking status writes (the CR-04 poisoning trap).
	@Override
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public StpMessageActionRequest processApproval(ActionApprovalRequest request) {

		return approvalDelegator.process(request, new ApprovalFlowHooks());
	}

	@Override
	@SneakyThrows
	public StpMessageActionRequest cancel(String requestId) {

		var request = get(requestId)
				.orElseThrow(() -> new ValidationException("Failed to locate the linked request"));

		if (StpMessageActionStatus.PENDING_AUTHORIZATION != request.getStatus()) {
			throw new ValidationException("The request is no longer eligible for cancellation");
		}

		// Only the maker withdraws their own request (admin break-glass aside) — cancel shares the
		// INITIATE authority, and without this check any maker could clear a colleague's queue.
		if (!request.getCreatedBy().equalsIgnoreCase(WebUtil.getUserId())
				&& !WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_ADMIN))) {
			throw new ValidationException("Only the user who raised the request can cancel it");
		}

		// The request row is NOT enough to prove nothing is in flight. An approver's vote commits
		// before the seconds-long trustlink call, so during that window the row still reads
		// PENDING_AUTHORIZATION while the resubmit is already on its way to RBZ — cancelling then
		// would flip a committed-APPROVED action to CANCELLED and race the hook's COMPLETED write,
		// leaving the portal showing CANCELLED for a resubmit that actually fired.
		// An absent action is left permissive: with nothing queued, no approval can land, so the
		// orphaned request row is safe to close.
		var queuedAction = actionService.getActionByResource(request.getId(), WebUtil.getParticipantId());
		if (queuedAction.isPresent() && !CANCELLABLE_ACTION_STATUSES.contains(queuedAction.get().getStatus())) {
			throw new ValidationException("This request has already been decided and is being processed — "
					+ "it can no longer be cancelled");
		}

		// Invalidate the queued action FIRST so a stale approval cannot land mid-cancel.
		queuedAction.ifPresent(action -> {
			action.setStatus(ActionStatus.CANCELLED);
			actionService.put(action);
		});

		request.setStatus(StpMessageActionStatus.CANCELLED);
		var cancelled = put(request);

		var event = AuditEvent.builder()
				.action(AuditAction.STP_MESSAGE_RESUBMIT_CANCELLED)
				.result(AuditResult.SUCCESS)
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(request.getId())
				.build();
		event.with("paymentReference", request.getPaymentReference());
		auditEventPublisher.publish(event);

		return cancelled;
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<StpMessageActionRequest> getPendingForMessage(String swiftMessageId) {

		return repository.findFirstBySwiftMessageIdAndStatus(swiftMessageId,
				StpMessageActionStatus.PENDING_AUTHORIZATION);
	}

	@Override
	@Transactional(readOnly = true)
	public List<StpMessageActionRequest> getPendingForMessages(Collection<String> swiftMessageIds) {

		if (CollectionUtils.isEmpty(swiftMessageIds)) {
			return List.of();
		}
		return repository.findAllBySwiftMessageIdInAndStatus(swiftMessageIds,
				StpMessageActionStatus.PENDING_AUTHORIZATION);
	}

	@Override
	@Transactional(readOnly = true)
	public List<StpMessageActionRequest> getPendingRequests() {

		var scope = departmentScope();
		return scope == null
				? repository.findAllByStatusOrderByCreatedAsc(StpMessageActionStatus.PENDING_AUTHORIZATION)
				: repository.findQueueForGroup(StpMessageActionStatus.PENDING_AUTHORIZATION, scope);
	}

	@Override
	@Transactional(readOnly = true)
	public long countPending() {

		var scope = departmentScope();
		return scope == null
				? repository.countByStatus(StpMessageActionStatus.PENDING_AUTHORIZATION)
				: repository.countQueueForGroup(StpMessageActionStatus.PENDING_AUTHORIZATION, scope);
	}

	/**
	 * The department to narrow the approval queue to, or null for "show everything".
	 *
	 * <p>MIRRORS {@code AuthorizationServiceImpl.validateDepartmentSegregation} condition for
	 * condition, because the queue must promise exactly what approval will honour — a checker
	 * shown work they are then refused is the failure this queue exists to prevent:
	 * <ul>
	 *   <li>segregation off → no scoping;</li>
	 *   <li>viewer holds no APPROVE authority → no scoping, the rule never applies to them and a
	 *       read-only officer is entitled to see the whole outstanding picture. ROLE_ADMIN counts
	 *       as approve authority here for the same reason it does there (the break-glass), so an
	 *       admin who DOES sit in a department is scoped exactly as approval will scope them;</li>
	 *   <li>viewer has no department → no scoping (they are never refused).</li>
	 * </ul>
	 * Requests with a null groupId stay visible in every case — the query keeps them deliberately.
	 */
	private String departmentScope() {

		boolean mayApprove = WebUtil.hasPermission(String.valueOf(SystemPermission.STP_MESSAGE_RESUBMIT_APPROVE))
				|| WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_ADMIN));

		if (!serviceConfig.isDepartmentSegregationEnabled() || !mayApprove) {
			return null;
		}
		return WebUtil.getGroupId();
	}

	/** Variance points for {@link ApprovalDelegator} — the flow order lives there. */
	private final class ApprovalFlowHooks
			implements ApprovalDelegator.Hooks<StpMessageActionRequest, StpMessageActionRequest> {

		@Override
		@SneakyThrows
		public Optional<QueuedAction> resolveAction(ActionApprovalRequest request) {
			if (request.getStatus() == ApprovalStatus.REJECTED) {
				return actionService.getActionByResource(request.getResourceId(), WebUtil.getParticipantId());
			}
			//throws on miss — preserves the strict approve-path contract
			return Optional.of(actionService.getAndValidateAction(request.getActionId(), WebUtil.getParticipantId()));
		}

		@Override
		public Optional<StpMessageActionRequest> loadResource(QueuedAction action, ActionApprovalRequest request) {
			return get(action.getResourceId());
		}

		@Override
		public boolean isEligible(StpMessageActionRequest request) {
			return request.getStatus() == StpMessageActionStatus.PENDING_AUTHORIZATION;
		}

		@Override
		@SneakyThrows
		public StpMessageActionRequest actionNotFound(ActionApprovalRequest request) {
			throw new ValidationException("Approval action not found");
		}

		@Override
		@SneakyThrows
		public StpMessageActionRequest resourceNotFound(QueuedAction action) {
			throw new ValidationException("STP action request not found");
		}

		@Override
		@SneakyThrows
		public StpMessageActionRequest notEligible(StpMessageActionRequest request) {
			throw new ValidationException("The request is no longer eligible for approval");
		}

		@Override
		public StpMessageActionRequest approved(StpMessageActionRequest request, ActionApprovalRequest approval,
		                                        ActionResponseDto authResponse) {

			// The approval itself is already committed and audited by the delegator — whatever
			// trustlink says next, the DECISION stands and the queued action is consumed. Catch the
			// upstream failure HERE: the maker investigates and raises a fresh request; nothing may
			// rethrow and disturb the recorded approval (see processApproval's propagation note).
			try {
				var payload = SwiftMessageActionRequestDto.builder()
						.maker(fullNameOf(request.getCreatedBy()))
						.checker(WebUtil.getUserFullName())
						.reason(request.getReason())
						.build();

				SwiftMessageDetailDto updated = call("resubmit " + request.getSwiftMessageId(),
						() -> trustlinkClient.resubmitSwiftMessage(request.getSwiftMessageId(), payload));

				request.setStatus(StpMessageActionStatus.COMPLETED);
				put(request);

				var event = AuditEvent.builder()
						.action(AuditAction.STP_MESSAGE_RESUBMIT_COMPLETED)
						.result(AuditResult.SUCCESS)
						.resourceType(AUDIT_RESOURCE_TYPE)
						.resourceId(request.getId())
						.build();
				event.with("swiftMessageId", request.getSwiftMessageId());
				event.with("previousReference", request.getPaymentReference());
				event.with("newReference", updated.getPaymentReference());
				auditEventPublisher.publish(event);

			} catch (Exception e) {
				log.error("Approved STP resubmit {} failed upstream: {}", request.getId(), e.getMessage(), e);

				request.setStatus(StpMessageActionStatus.FAILED);
				request.setFailureMessage(e instanceof ValidationException
						? e.getMessage() : UPSTREAM_UNAVAILABLE);
				put(request);

				var event = AuditEvent.builder()
						.action(AuditAction.STP_MESSAGE_RESUBMIT_FAILED)
						.result(AuditResult.FAILURE)
						.resourceType(AUDIT_RESOURCE_TYPE)
						.resourceId(request.getId())
						.failureReason(request.getFailureMessage())
						.build();
				event.with("swiftMessageId", request.getSwiftMessageId());
				event.with("paymentReference", request.getPaymentReference());
				auditEventPublisher.publish(event);
			}
			return request;
		}

		@Override
		public StpMessageActionRequest partiallyApproved(StpMessageActionRequest request,
		                                                 ActionResponseDto authResponse) {
			// EXTENDED/TIERED first vote: still pending, nothing to change locally — the delegator
			// has already recorded the VERIFIED decision.
			return request;
		}

		@Override
		public StpMessageActionRequest rejected(StpMessageActionRequest request, ActionApprovalRequest approval,
		                                        ActionResponseDto authResponse) {

			request.setStatus(StpMessageActionStatus.REJECTED);
			request.setFailureMessage(approval.getMessage());
			put(request);

			// Tell the maker straight away — their request is dead and the message still needs help.
			userService.get(request.getCreatedBy()).ifPresent(maker ->
					notificationService.sendEmail(new String[]{maker.getEmail()},
							String.format("Your STP Resubmit Request Was Rejected | %s", WebUtil.getParticipantName()),
							ServiceUtils.getStpMessageActionRejectedEmailNotification(request,
									WebUtil.getUserFullName(), serviceConfig.getAppBaseUrl()), true));

			return request;
		}

		@Override
		@SneakyThrows
		public StpMessageActionRequest unhandled(ActionResponseDto authResponse) {
			// Error response (e.g. already approved, unauthorized) — do not persist to entity
			throw new ValidationException(authResponse.getResponseDescription());
		}
	}

	// Approvers scoped to the maker's department when segregation is on — mirrors
	// AuthorizationServiceImpl.validateDepartmentSegregation so notify and approve agree.
	private void notifyApprovers(StpMessageActionRequest request, QueuedAction queuedAction) {

		List<User> approvers;
		if (serviceConfig.isDepartmentSegregationEnabled() && queuedAction.getGroupId() != null) {
			approvers = userService.getClientUsersByPermissionAndGroup(
					WebUtil.getParticipantId(), SystemPermission.STP_MESSAGE_RESUBMIT_APPROVE,
					queuedAction.getGroupId());
		} else {
			approvers = userService.getClientUsersByPermission(
					WebUtil.getParticipantId(), SystemPermission.STP_MESSAGE_RESUBMIT_APPROVE);
		}

		if (CollectionUtils.isEmpty(approvers)) {
			// Loud, not fatal: the request still sits on the portal, but nobody was told.
			log.warn("STP resubmit {} raised but NO holders of {} to notify", request.getId(),
					SystemPermission.STP_MESSAGE_RESUBMIT_APPROVE);
			return;
		}

		var approverEmails = approvers.stream().map(User::getEmail).toArray(String[]::new);
		var notificationContent = ServiceUtils.getStpMessageActionApprovalRequiredEmailNotification(
				request, WebUtil.getUserFullName(), serviceConfig.getAppBaseUrl());
		var subject = String.format("STP Message Resubmit Approval Needed | %s [%s]",
				WebUtil.getParticipantName(),
				org.apache.commons.lang3.StringUtils.substring(queuedAction.getId(), 0, 4));
		notificationService.sendEmail(approverEmails, subject, notificationContent, true);
	}

	// NOT_SUPPORTED: every count below is an upstream Feign call, and the only local read is the
	// pending count. Holding a pooled connection open across three network round trips starves the
	// pool for no benefit — same reasoning as processApproval above.
	@Override
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public StpMessagesSummaryDto getSummary() throws ValidationException {

		// Three count-only searches (size 1, totalElements is the count) — each is an indexed count
		// upstream. Runs once per messages-page load; cache it if the page ever polls.
		// FAILED and ERROR are counted in ONE call, on the same comma-separated status the tile's
		// click-through preset sends — count and list must never disagree.
		//
		// There is deliberately no failed-OUTBOUND count: the outbound path only ever writes
		// SUBMITTED (an MT103 generation failure leaves the row PENDING and retries on the next
		// poll), FAILED/ERROR are written by the inbound settlement path alone, and trustlink's
		// verdict is never read back — so an outbound failure count is structurally always zero.
		var today = LocalDate.now();
		return StpMessagesSummaryDto.builder()
				.failedInbound(count("INBOUND", FAILED_STATUSES, null))
				.heldOutbound(count("OUTBOUND", "PENDING", null))
				.settledToday(count(null, "SETTLED", today))
				.awaitingApproval(countPending())
				.build();
	}

	private long count(String direction, String status, LocalDate from) throws ValidationException {

		var page = call(String.format("summary %s %s", direction, status),
				() -> trustlinkClient.searchSwiftMessages(0, 1, from, null, direction, status,
						null, null, null, null, null, null));
		return page == null ? 0 : page.getTotalElements();
	}

	@Override
	@Transactional(readOnly = true)
	public StpMessageActionDto toDto(StpMessageActionRequest request) {

		return StpMessageActionDto.builder()
				.id(request.getId())
				.swiftMessageId(request.getSwiftMessageId())
				.actionType(String.valueOf(request.getActionType()))
				.status(String.valueOf(request.getStatus()))
				.paymentReference(request.getPaymentReference())
				.amount(request.getAmount())
				.currency(request.getCurrency())
				.reason(request.getReason())
				.failureMessage(request.getFailureMessage())
				.maker(request.getCreatedBy())
				.makerName(fullNameOf(request.getCreatedBy()))
				.created(request.getCreated())
				.build();
	}

	/** The name the timeline shows for maker/checker — a person, not a UUID. */
	private String fullNameOf(String userId) {

		return userService.get(userId)
				.map(user -> String.format("%s %s", user.getFirstName(), user.getLastName()).trim())
				.orElse(userId);
	}

	private <T> T call(String description, Supplier<T> upstreamCall) throws ValidationException {

		return TrustlinkCalls.call(log, "STP message action " + description,
				UPSTREAM_UNAVAILABLE, MESSAGE_NOT_FOUND, upstreamCall);
	}

	@Override
	public JpaCrudRepository<StpMessageActionRequest> getRepository() {

		return repository;
	}
}
