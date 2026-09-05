package zw.co.innbucks.online.banking.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import zw.co.innbucks.core.dto.trustlink.SwiftMessageRepairRequestDto;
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
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.util.ResponseCodes;
import zw.co.innbucks.online.banking.util.ServiceUtils;
import zw.co.innbucks.online.banking.util.WebUtil;
import zw.co.innbucks.online.banking.config.ServiceConfig;

import zw.co.innbucks.online.banking.domain.dto.StpMessageActionDto;
import zw.co.innbucks.online.banking.domain.dto.StpMessagesSummaryDto;
import java.time.LocalDate;
import java.util.function.Supplier;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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

	/** Inbound rows repair/reprocess may revive — mirrors trustlink's rule, same fail-fast rationale. */
	private static final Set<String> INBOUND_RETRYABLE_STATUSES = Set.of("FAILED", "ERROR");

	/**
	 * The repair whitelist, in trustlink field-name form and DECLARATION ORDER (the JSON the
	 * checker's diff renders follows it). trustlink is the whitelist AUTHORITY — this mirror only
	 * exists so the maker fails fast instead of after a checker approved.
	 */
	private static final List<String> REPAIRABLE_FIELDS =
			List.of("beneficiaryAccount", "beneficiaryName", "paymentNarration");

	/** MT103 :70: carries 4×35 characters — the narration cap the repair modal also enforces. */
	private static final int MAX_NARRATION_LENGTH = 140;

	/** trustlink's whitelisted columns are varchar(255) — over-long values must fail as a friendly 400. */
	private static final int MAX_REPAIR_VALUE_LENGTH = 255;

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
	final SystemSettingService              systemSettingService;
	final ObjectMapper                      objectMapper;

	/**
	 * The per-verb constants: one entity and one approval flow, three {@link Action}s with their
	 * own permission pairs and audit trails. Everything verb-specific the shared code needs lives
	 * here, so adding a fourth verb is one more case — not another copy of the flow.
	 */
	private record ActionProfile(Action action, SystemPermission approvePermission, AuditAction requested,
	                             AuditAction cancelled, AuditAction completed, AuditAction failed, String verb) {}

	private static ActionProfile profile(StpMessageActionType type) {

		return switch (type) {
			case RESUBMIT -> new ActionProfile(Action.STP_MESSAGE_RESUBMIT,
					SystemPermission.STP_MESSAGE_RESUBMIT_APPROVE,
					AuditAction.STP_MESSAGE_RESUBMIT_REQUESTED, AuditAction.STP_MESSAGE_RESUBMIT_CANCELLED,
					AuditAction.STP_MESSAGE_RESUBMIT_COMPLETED, AuditAction.STP_MESSAGE_RESUBMIT_FAILED,
					"resubmit");
			case REPAIR -> new ActionProfile(Action.STP_MESSAGE_REPAIR,
					SystemPermission.STP_MESSAGE_REPAIR_APPROVE,
					AuditAction.STP_MESSAGE_REPAIR_REQUESTED, AuditAction.STP_MESSAGE_REPAIR_CANCELLED,
					AuditAction.STP_MESSAGE_REPAIR_COMPLETED, AuditAction.STP_MESSAGE_REPAIR_FAILED,
					"repair");
			case REPROCESS -> new ActionProfile(Action.STP_MESSAGE_REPROCESS,
					SystemPermission.STP_MESSAGE_REPROCESS_APPROVE,
					AuditAction.STP_MESSAGE_REPROCESS_REQUESTED, AuditAction.STP_MESSAGE_REPROCESS_CANCELLED,
					AuditAction.STP_MESSAGE_REPROCESS_COMPLETED, AuditAction.STP_MESSAGE_REPROCESS_FAILED,
					"reprocess");
		};
	}

	@Override
	public ActionResponseDto requestResubmit(String swiftMessageId, String reason) throws ValidationException {

		validateReason(reason, "resubmit");

		// Fail fast on the maker's screen: trustlink re-validates on the approved call, but the
		// maker should learn NOW that the message is not resubmitable, not after a checker approved.
		var message = call("detail " + swiftMessageId, () -> trustlinkClient.getSwiftMessage(swiftMessageId));
		if (!"OUTBOUND".equals(message.getDirection()) || !RESUBMITABLE_STATUSES.contains(message.getStatus())) {
			throw new ValidationException(String.format(
					"Only submitted or failed outbound messages can be resubmitted — this message is %s %s",
					message.getDirection(), message.getStatus()));
		}

		return raise(StpMessageActionType.RESUBMIT, swiftMessageId, message, reason, null, Map.of());
	}

	@Override
	public ActionResponseDto requestRepair(String swiftMessageId, String reason, Map<String, String> changes)
			throws ValidationException {

		validateReason(reason, "repair");

		var message = call("detail " + swiftMessageId, () -> trustlinkClient.getSwiftMessage(swiftMessageId));
		requireRetryableInbound(message, "repaired");

		var effective = normalizedRepairChanges(changes, message);

		// Field NAMES only in the audit details — the full before/after lives on the trustlink
		// timeline; the OB record stays compact and PII-light.
		return raise(StpMessageActionType.REPAIR, swiftMessageId, message, reason, json(effective),
				Map.of("changedFields", String.join(", ", effective.keySet())));
	}

	@Override
	public ActionResponseDto requestReprocess(String swiftMessageId, String reason) throws ValidationException {

		validateReason(reason, "reprocess");

		var message = call("detail " + swiftMessageId, () -> trustlinkClient.getSwiftMessage(swiftMessageId));
		requireRetryableInbound(message, "reprocessed");

		// Snapshot of WHICH failure ops decided to retry — the retry itself clears these fields
		// upstream, so the audit record is where the context survives.
		var extra = new LinkedHashMap<String, Object>();
		extra.put("originalResponseCode", message.getResponseCode());
		extra.put("originalResponseDescription", message.getResponseDescription());

		return raise(StpMessageActionType.REPROCESS, swiftMessageId, message, reason, null, extra);
	}

	/**
	 * The shared trunk of every request verb: one-in-flight guard, the local request row, the
	 * queued action, approver notification and the REQUESTED audit record. The verbs differ only
	 * in eligibility (checked by the caller BEFORE this) and in the extra context their audit
	 * record carries.
	 */
	private ActionResponseDto raise(StpMessageActionType type, String swiftMessageId,
	                                SwiftMessageDetailDto message, String reason,
	                                String proposedChangesJson, Map<String, Object> extraAuditDetails)
			throws ValidationException {

		var profile = profile(type);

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
					.actionType(type)
					.status(StpMessageActionStatus.PENDING_AUTHORIZATION)
					.paymentReference(message.getPaymentReference())
					.amount(message.getAmount())
					.currency(message.getCurrency() == null ? null : message.getCurrency().name())
					.createdBy(WebUtil.getUserId())
					// Same value the QueuedAction below is built with, read once in the same instant.
					.groupId(WebUtil.getGroupId())
					.reason(reason.trim())
					.proposedChanges(proposedChangesJson)
					.build());
		} catch (DataIntegrityViolationException e) {
			// The check above is check-then-insert, so two makers can both pass it. The partial
			// unique index (docs/db/stp-message-action-pending-unique.sql) is what actually makes
			// the duplicate impossible; the loser lands here and gets the same refusal as the
			// maker who simply arrived second.
			log.info("Concurrent {} request refused for swift message {}", profile.verb(), swiftMessageId);
			throw new ValidationException(ALREADY_PENDING);
		}

		var queuedAction = QueuedAction.builder()
				.action(profile.action())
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

		notifyApprovers(profile, request, queuedAction);

		var event = AuditEvent.builder()
				.action(profile.requested())
				.result(AuditResult.SUCCESS)
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(request.getId())
				.build();
		event.with("swiftMessageId", swiftMessageId);
		event.with("paymentReference", request.getPaymentReference());
		event.with("amount", request.getAmount());
		event.with("currency", request.getCurrency());
		event.with("reason", request.getReason());
		extraAuditDetails.forEach(event::with);
		auditEventPublisher.publish(event);

		return ActionResponseDto.builder()
				.resourceId(request.getId())
				.responseCode(ResponseCodes.TRAN_PENDING_AUTHORIZATION)
				.twoFactorAuthEnabled(actionResponse.isTwoFactorAuthEnabled())
				.responseDescription(String.format("The %s request has been raised and is now pending "
						+ "approval by another user.", profile.verb()))
				.build();
	}

	private static void validateReason(String reason, String verb) throws ValidationException {

		if (!StringUtils.hasText(reason)) {
			throw new ValidationException(String.format("A reason is required to request a %s", verb));
		}
		if (reason.trim().length() > 500) {
			throw new ValidationException("The reason must be 500 characters or fewer");
		}
	}

	/** Mirrors trustlink's inbound retry rule so the maker gets the refusal instantly, not post-approval. */
	private static void requireRetryableInbound(SwiftMessageDetailDto message, String verb)
			throws ValidationException {

		if (!"INBOUND".equals(message.getDirection()) || !INBOUND_RETRYABLE_STATUSES.contains(message.getStatus())) {
			throw new ValidationException(String.format(
					"Only failed inbound messages can be %s — this message is %s %s",
					verb, message.getDirection(), message.getStatus()));
		}
	}

	/**
	 * Client-side mirror of trustlink's whitelist validation, plus the one rule that is OURS: a
	 * value equal to the message's current one is dropped, and a proposal that changes nothing is
	 * refused — the checker's diff must show real changes, and a repair that edits nothing is a
	 * reprocess wearing the wrong permission. Values are trimmed; blank clears name/narration
	 * (the settlement falls back to an account inquiry for a missing name) but never the account.
	 * Iterates {@link #REPAIRABLE_FIELDS} so the JSON key order is deterministic.
	 */
	private LinkedHashMap<String, String> normalizedRepairChanges(Map<String, String> changes,
	                                                              SwiftMessageDetailDto message)
			throws ValidationException {

		if (CollectionUtils.isEmpty(changes)) {
			throw new ValidationException("At least one field change is required for a repair");
		}

		var unknown = changes.keySet().stream()
				.filter(key -> !REPAIRABLE_FIELDS.contains(key))
				.findFirst();
		if (unknown.isPresent()) {
			throw new ValidationException(String.format(
					"Field '%s' cannot be repaired — repairable fields are %s",
					unknown.get(), String.join(", ", REPAIRABLE_FIELDS)));
		}

		var current = new LinkedHashMap<String, String>();
		current.put("beneficiaryAccount", message.getBeneficiaryAccount());
		current.put("beneficiaryName", message.getBeneficiaryName());
		current.put("paymentNarration", message.getPaymentNarration());

		var normalized = new LinkedHashMap<String, String>();

		for (var field : REPAIRABLE_FIELDS) {
			if (!changes.containsKey(field)) {
				continue;
			}

			var raw = changes.get(field);
			var value = raw == null || raw.isBlank() ? null : raw.trim();

			if ("beneficiaryAccount".equals(field) && value == null) {
				throw new ValidationException("Beneficiary account cannot be blank");
			}
			if ("paymentNarration".equals(field) && value != null && value.length() > MAX_NARRATION_LENGTH) {
				throw new ValidationException(String.format(
						"The narration must be %d characters or fewer", MAX_NARRATION_LENGTH));
			}
			if (value != null && value.length() > MAX_REPAIR_VALUE_LENGTH) {
				throw new ValidationException(String.format("%s exceeds %d characters",
						field, MAX_REPAIR_VALUE_LENGTH));
			}

			if (Objects.equals(value, current.get(field))) {
				continue;
			}
			normalized.put(field, value);
		}

		if (normalized.isEmpty()) {
			throw new ValidationException("The proposed values match the message — nothing to repair. "
					+ "Use reprocess to retry the settlement unchanged.");
		}
		return normalized;
	}

	/** The proposal IS the payload, so a serialisation surprise must refuse the request, not lose data. */
	private String json(Map<String, String> values) throws ValidationException {

		try {
			return objectMapper.writeValueAsString(values);
		} catch (JsonProcessingException e) {
			log.error("Failed to serialise repair changes {}", values.keySet(), e);
			throw new ValidationException("The proposed changes could not be processed");
		}
	}

	/** A corrupt stored proposal must fail the approval VISIBLY (FAILED + message), never apply garbage. */
	private Map<String, String> parseChanges(String proposedChanges) throws ValidationException {

		try {
			return objectMapper.readValue(proposedChanges, new TypeReference<LinkedHashMap<String, String>>() {});
		} catch (Exception e) {
			log.error("Stored repair changes are unreadable: {}", proposedChanges, e);
			throw new ValidationException("The stored repair changes could not be read — raise a fresh request");
		}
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
				.action(profile(request.getActionType()).cancelled())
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
	public List<StpMessageActionRequest> getHistoryForMessage(String swiftMessageId) {

		return repository.findAllBySwiftMessageIdOrderByCreatedAsc(swiftMessageId);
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

		// ANY of the three verbs' APPROVE authorities makes the viewer an approver — the queue
		// mixes all three action types, and approval scopes each by the same department rule.
		boolean mayApprove = WebUtil.hasPermission(String.valueOf(SystemPermission.STP_MESSAGE_RESUBMIT_APPROVE))
				|| WebUtil.hasPermission(String.valueOf(SystemPermission.STP_MESSAGE_REPAIR_APPROVE))
				|| WebUtil.hasPermission(String.valueOf(SystemPermission.STP_MESSAGE_REPROCESS_APPROVE))
				|| WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_ADMIN));

		if (!systemSettingService.isDepartmentSegregationEnabled() || !mayApprove) {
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

			var profile = profile(request.getActionType());

			// The approval itself is already committed and audited by the delegator — whatever
			// trustlink says next, the DECISION stands and the queued action is consumed. Catch the
			// upstream failure HERE: the maker investigates and raises a fresh request; nothing may
			// rethrow and disturb the recorded approval (see processApproval's propagation note).
			try {
				var updated = instructUpstream(request);

				request.setStatus(StpMessageActionStatus.COMPLETED);
				put(request);

				var event = AuditEvent.builder()
						.action(profile.completed())
						.result(AuditResult.SUCCESS)
						.resourceType(AUDIT_RESOURCE_TYPE)
						.resourceId(request.getId())
						.build();
				event.with("swiftMessageId", request.getSwiftMessageId());
				if (request.getActionType() == StpMessageActionType.RESUBMIT) {
					// A resubmit is the one verb that ROTATES the reference upstream.
					event.with("previousReference", request.getPaymentReference());
					event.with("newReference", updated.getPaymentReference());
				} else {
					event.with("paymentReference", request.getPaymentReference());
				}
				auditEventPublisher.publish(event);

			} catch (Exception e) {
				log.error("Approved STP {} {} failed upstream: {}", profile.verb(), request.getId(),
						e.getMessage(), e);

				request.setStatus(StpMessageActionStatus.FAILED);
				request.setFailureMessage(e instanceof ValidationException
						? e.getMessage() : UPSTREAM_UNAVAILABLE);
				put(request);

				var event = AuditEvent.builder()
						.action(profile.failed())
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

		/** The verb-specific upstream instruction; everything around it is shared flow. */
		private SwiftMessageDetailDto instructUpstream(StpMessageActionRequest request) throws ValidationException {

			var maker = fullNameOf(request.getCreatedBy());
			var checker = WebUtil.getUserFullName();

			return switch (request.getActionType()) {
				case RESUBMIT -> call("resubmit " + request.getSwiftMessageId(),
						() -> trustlinkClient.resubmitSwiftMessage(request.getSwiftMessageId(),
								SwiftMessageActionRequestDto.builder()
										.maker(maker).checker(checker).reason(request.getReason()).build()));
				case REPAIR -> {
					// Parsed BEFORE the call so a corrupt proposal fails the approval without ever
					// reaching trustlink.
					var changes = parseChanges(request.getProposedChanges());
					yield call("repair " + request.getSwiftMessageId(),
							() -> trustlinkClient.repairSwiftMessage(request.getSwiftMessageId(),
									SwiftMessageRepairRequestDto.builder()
											.maker(maker).checker(checker).reason(request.getReason())
											.changes(changes).build()));
				}
				case REPROCESS -> call("reprocess " + request.getSwiftMessageId(),
						() -> trustlinkClient.reprocessSwiftMessage(request.getSwiftMessageId(),
								SwiftMessageActionRequestDto.builder()
										.maker(maker).checker(checker).reason(request.getReason()).build()));
			};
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
							String.format("Your STP %s Request Was Rejected | %s",
									WebUtil.getDisplayText(String.valueOf(request.getActionType())),
									WebUtil.getParticipantName()),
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
	private void notifyApprovers(ActionProfile profile, StpMessageActionRequest request,
	                             QueuedAction queuedAction) {

		List<User> approvers;
		if (systemSettingService.isDepartmentSegregationEnabled() && queuedAction.getGroupId() != null) {
			approvers = userService.getClientUsersByPermissionAndGroup(
					WebUtil.getParticipantId(), profile.approvePermission(), queuedAction.getGroupId());
		} else {
			approvers = userService.getClientUsersByPermission(
					WebUtil.getParticipantId(), profile.approvePermission());
		}

		if (CollectionUtils.isEmpty(approvers)) {
			// Loud, not fatal: the request still sits on the portal, but nobody was told.
			log.warn("STP {} {} raised but NO holders of {} to notify", profile.verb(), request.getId(),
					profile.approvePermission());
			return;
		}

		var approverEmails = approvers.stream().map(User::getEmail).toArray(String[]::new);
		var notificationContent = ServiceUtils.getStpMessageActionApprovalRequiredEmailNotification(
				request, WebUtil.getUserFullName(), serviceConfig.getAppBaseUrl());
		var subject = String.format("STP Message %s Approval Needed | %s [%s]",
				WebUtil.getDisplayText(String.valueOf(request.getActionType())),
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

		// Five count-only searches (size 1, totalElements is the count) — each is an indexed count
		// upstream. Runs once per messages-page load (plus a tab-refocus refresh); cache it if the
		// page ever polls. FAILED and ERROR are counted in ONE call, on the same comma-separated
		// status the tile's click-through preset sends — count and list must never disagree.
		//
		// Failed inbound is WINDOWED to the messages date-range cap (the SAME setting that bounds
		// the list filter and the export, so the tile's click-through preset can always apply the
		// identical range): failures that predate the repair feature will never be actioned from
		// here, and an unwindowed count only ratchets upward into a number ops learns to ignore.
		//
		// There is deliberately no failed-OUTBOUND count: the outbound path only ever writes
		// SUBMITTED (an MT103 generation failure leaves the row PENDING and retries on the next
		// poll), FAILED/ERROR are written by the inbound settlement path alone, and trustlink's
		// verdict is never read back — so an outbound failure count is structurally always zero.
		var today = LocalDate.now();
		// minus(cap - 1): a cap of 31 means "today and the 30 days before it" — the widest range
		// the daterangepicker's maxSpan accepts, so the preset the tile applies is always legal.
		var failedWindowStart = today.minusDays(Math.max(systemSettingService.getStpMessagesMaxRangeDays(), 1) - 1L);
		return StpMessagesSummaryDto.builder()
				.failedInbound(count("INBOUND", FAILED_STATUSES, failedWindowStart))
				.heldOutbound(count("OUTBOUND", "PENDING", null))
				.settledToday(count(null, "SETTLED", today))
				.receivedToday(count("INBOUND", null, today))
				// SUBMITTED rather than all-outbound: "sent" means handed to TrustLink, and a PENDING
				// row raised today has not gone anywhere yet (it is the held tile's business).
				.sentToday(count("OUTBOUND", "SUBMITTED", today))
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
				.proposedChanges(request.getProposedChanges())
				.failureMessage(request.getFailureMessage())
				.maker(request.getCreatedBy())
				.makerName(fullNameOf(request.getCreatedBy()))
				.created(request.getCreated())
				.updated(request.getUpdated())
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
