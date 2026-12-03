package zw.co.innbucks.online.banking.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.BackOfficeChangeRequestDto;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeChangeRequestStatus;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.mapper.BackOfficeChangeRequestMapper;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.repository.BackOfficeChangeRequestRepository;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.BackOfficeChangeHandler;
import zw.co.innbucks.online.banking.service.BackOfficeChangeRequestService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.util.QueryFilters;
import zw.co.innbucks.online.banking.util.ResponseCodes;
import zw.co.innbucks.online.banking.util.ServiceUtils;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.Set;

/**
 * Dual control over back office changes to a client.
 *
 * <p>The shape is the one the STP message actions already prove in production: the maker's call
 * lands here as a request row carrying the SERIALIZED payload, the standard queued-action machinery
 * decides it (maker ≠ checker, 2FA, department segregation, optimistic locking — all inherited, none
 * re-implemented), and the operation's handler runs only inside the approval callback.
 *
 * <p>The one behaviour worth stating plainly: creating a client user emails that person their login
 * link. Because the real user is created in the handler and nowhere else, that email cannot go out
 * on a capture — which is the whole reason this gate exists.
 */
@Slf4j
@Service
@Transactional
public class BackOfficeChangeRequestServiceImpl extends AbstractJpaCrudService<BackOfficeChangeRequest>
		implements BackOfficeChangeRequestService {

	static final String AUDIT_RESOURCE_TYPE = "BackOfficeChangeRequest";

	/**
	 * The only action states a maker may still withdraw from. Named by EXCLUSION of the decided states
	 * on purpose: a new intermediate approval state should default to cancellable, while anything
	 * already decided stays closed.
	 */
	private static final Set<ActionStatus> CANCELLABLE_ACTION_STATUSES =
			Set.of(ActionStatus.PENDING, ActionStatus.PARTIALLY_APPROVED);

	/**
	 * How far back the "approved but not applied" alarm looks, on BOTH surfaces that raise it — the
	 * count behind the chip and the card, and the per-client list behind a client's own badge. FAILED
	 * is terminal and nothing clears it — re-capturing writes a NEW row — so an all-time figure only
	 * ever climbs and eventually stops being read. Two days keeps it an alarm about what just
	 * happened. Every surface that shows it must also say the window, or it answers a question it
	 * does not appear to answer.
	 */
	private static final int FAILED_LOOKBACK_DAYS = 2;

	private static final String TARGET_MOVED =
			"This record was changed by someone else while the request was waiting — capture it again";

	// Every surface that shows this already SAYS the change was approved and not applied — the request
	// page prefixes it, the email and the toast head with it. Repeating that here made the one line
	// that should add something read as the sentence before it, said twice.
	private static final String EXECUTION_FAILED =
			"No reason was reported. Capture the change again once the problem is understood.";

	private final BackOfficeChangeRequestRepository repository;
	private final Map<BackOfficeOperation, BackOfficeChangeHandler> handlers =
			new EnumMap<>(BackOfficeOperation.class);
	private final ActionService                 actionService;
	private final AuthorizationService          authorizationService;
	private final ApprovalDelegator             approvalDelegator;
	private final AuditEventPublisher           auditEventPublisher;
	private final NotificationService           notificationService;
	private final UserService                   userService;
	private final ParticipantService            participantService;
	private final BackOfficeChangeRequestMapper mapper;
	private final ServiceConfig                 serviceConfig;
	private final SystemSettingService          systemSettingService;
	private final ObjectMapper                  objectMapper;
	private final ClientChangeNotices           clientNotices;

	public BackOfficeChangeRequestServiceImpl(BackOfficeChangeRequestRepository repository,
	                                          List<BackOfficeChangeHandler> handlerBeans,
	                                          ActionService actionService,
	                                          AuthorizationService authorizationService,
	                                          ApprovalDelegator approvalDelegator,
	                                          AuditEventPublisher auditEventPublisher,
	                                          NotificationService notificationService,
	                                          UserService userService,
	                                          ParticipantService participantService,
	                                          BackOfficeChangeRequestMapper mapper,
	                                          ServiceConfig serviceConfig,
	                                          SystemSettingService systemSettingService,
	                                          ObjectMapper objectMapper,
	                                          ClientChangeNotices clientNotices) {

		this.repository = repository;
		this.actionService = actionService;
		this.authorizationService = authorizationService;
		this.approvalDelegator = approvalDelegator;
		this.auditEventPublisher = auditEventPublisher;
		this.notificationService = notificationService;
		this.userService = userService;
		this.participantService = participantService;
		this.mapper = mapper;
		this.serviceConfig = serviceConfig;
		this.systemSettingService = systemSettingService;
		this.objectMapper = objectMapper;
		this.clientNotices = clientNotices;
		handlerBeans.forEach(handler -> handlers.put(handler.operation(), handler));
	}

	/**
	 * The per-family constants: two approval domains, so an admin can hand out the right to capture
	 * onboarding without also handing out the right to change a live client's users. Everything
	 * family-specific the shared flow needs lives here, so a third domain would be one more case
	 * rather than another copy of the flow.
	 */
	private record OperationProfile(Action action, SystemPermission approvePermission, AuditAction requested,
	                                AuditAction cancelled, AuditAction completed, AuditAction failed,
	                                String family) {}

	private static final OperationProfile ONBOARDING = new OperationProfile(Action.CLIENT_ONBOARDING,
			SystemPermission.ONBOARDING_APPROVE, AuditAction.ONBOARDING_REQUEST_INITIATED,
			AuditAction.ONBOARDING_REQUEST_CANCELLED, AuditAction.ONBOARDING_REQUEST_COMPLETED,
			AuditAction.ONBOARDING_REQUEST_FAILED, "onboarding");

	private static final OperationProfile MAINTENANCE = new OperationProfile(Action.CLIENT_MAINTENANCE,
			SystemPermission.CLIENT_MAINTAIN_APPROVE, AuditAction.CLIENT_MAINTENANCE_REQUEST_INITIATED,
			AuditAction.CLIENT_MAINTENANCE_REQUEST_CANCELLED, AuditAction.CLIENT_MAINTENANCE_REQUEST_COMPLETED,
			AuditAction.CLIENT_MAINTENANCE_REQUEST_FAILED, "client change");

	/**
	 * Which approval domain an operation belongs to. Every value is listed rather than falling to a
	 * default, so adding an operation is a compile error until somebody decides which permission pair
	 * should govern it — the alternative is a new operation quietly inheriting whichever one the
	 * default happened to name.
	 */
	static OperationProfile profile(BackOfficeOperation operation) {

		return switch (operation) {
			case CREATE_CORPORATE_USER, LINK_CLIENT_ACCOUNT, CONFIGURE_APPROVAL_TIERS,
					CREATE_INDIVIDUAL_CLIENT, BULK_ONBOARD_INDIVIDUALS, BULK_ONBOARD_CORPORATES -> ONBOARDING;
			case UPDATE_CLIENT_DETAILS, CHANGE_CLIENT_STATUS, UPDATE_USER_DETAILS, UPDATE_USER_PERMISSIONS,
					CHANGE_USER_STATUS, UNLINK_CLIENT_ACCOUNT, DELETE_CORPORATE_USER, CONVERT_TO_INDIVIDUAL,
					GRANT_PROFILE_ACCESS, UPDATE_PROFILE_ACCESS_PERMISSIONS, CHANGE_PROFILE_ACCESS_STATUS,
					REVOKE_PROFILE_ACCESS, DELETE_INDIVIDUAL_PROFILE -> MAINTENANCE;
		};
	}

	@Override
	public boolean isEnabled() {

		return serviceConfig.isOnboardingMakerCheckerEnabled();
	}

	@Override
	@SneakyThrows
	public ActionResponseDto submit(BackOfficeOperation operation, String clientId, String targetId,
	                                String displayName, Object payload) throws ValidationException {

		var profile = profile(operation);
		var handler = handler(operation);
		var client = clientId == null ? Optional.<Participant>empty() : participantService.get(clientId);

		var request = BackOfficeChangeRequest.builder()
				.operation(operation)
				.status(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION)
				.clientId(clientId)
				.targetId(targetId)
				.displayName(displayName)
				.clientName(client.map(Participant::getName).orElse(null))
				.createdBy(WebUtil.getUserId())
				.initiatorName(WebUtil.getUserFullName())
				// Same value the QueuedAction below is built with, read once in the same instant.
				.groupId(WebUtil.getGroupId())
				.payload(serialise(payload))
				.build();

		// These are CLIENT changes. The bank's own participant is never a valid target: a "corporate
		// user" captured against it would be created as a back-office login carrying whatever roles
		// the payload names, which is the admin Users screen's job and its permission's alone.
		if (client.map(Participant::getParticipantType).filter(ParticipantType.BACK_OFFICE::equals).isPresent()) {
			var refusal = "Back office users are managed from Admin - Users, not as a client change";
			auditDenied(profile, request, refusal);
			throw new ValidationException(refusal);
		}

		// Handler validation first: an impossible request must be refused on the maker's screen, not
		// discovered by a checker who has already approved it.
		try {
			handler.validate(request);
		} catch (Exception e) {
			auditDenied(profile, request, e.getMessage());
			throw e;
		}

		// Dual control switched off: apply the change here and now, exactly as the screen did before
		// this gate existed. Keeping the fallback INSIDE the service means the browser never has to
		// know which mode the bank is running in, so a switch flipped mid-session cannot leave a
		// screen posting to a path that no longer does what it expects.
		if (!isEnabled()) {
			requireLegacyAuthority(profile, request, client.map(Participant::getParticipantType).orElse(null));
			return applyDirectly(profile, handler, request);
		}

		request.setBeforeSnapshot(handler.snapshot(request));

		// One in-flight change per record PER OPERATION: two makers editing the same user leaves the
		// checker holding two conflicting proposals, and whichever is approved second silently undoes
		// the first. Keyed on the operation as well as the record because several operations target
		// the client id itself — an unqualified key would let a routine details edit sitting in the
		// queue block an urgent deactivation of the same client. Cross-operation staleness is still
		// caught at apply time by the snapshot comparison.
		if (targetId != null) {
			var inFlight = repository.findFirstByTargetIdAndOperationAndStatus(targetId, operation,
					BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION);
			if (inFlight.isPresent()) {
				var refusal = alreadyPending(operation);
				auditDenied(profile, request, refusal);
				throw new ValidationException(refusal);
			}
		}

		BackOfficeChangeRequest saved;
		try {
			saved = post(request);
		} catch (DataIntegrityViolationException e) {
			// The check above is check-then-insert, so two makers can both pass it. The partial unique
			// index is what actually makes the duplicate impossible; the loser lands here and is given
			// the same refusal as the maker who simply arrived second.
			log.info("Concurrent {} request refused for target {}", operation, targetId);
			var refusal = alreadyPending(operation);
			auditDenied(profile, request, refusal);
			throw new ValidationException(refusal);
		}

		var queuedAction = QueuedAction.builder()
				.action(profile.action())
				.status(ActionStatus.PENDING)
				.resourceId(saved.getId())
				// The BACK OFFICE participant, never the client being changed: the engine derives the
				// auth type from whatever sits here, and pointing it at the target would route a bank
				// approval through the CLIENT's approvers and their tiers.
				.clientId(WebUtil.getParticipantId())
				.createdBy(WebUtil.getUserId())
				.groupId(WebUtil.getGroupId())
				.build();

		ActionResponseDto actionResponse;
		try {
			// No amount: onboarding a client is not a payment. Both actions are listed as amount-less in
			// the engine, so a tiered back office still resolves a tier for them.
			actionResponse = authorizationService.initiateAction(queuedAction);
		} catch (Exception e) {
			// The engine refuses a maker over their pending-request limit by THROWING, and a checked
			// exception does not roll this transaction back — so without this the row above would
			// commit as pending with no action to decide it, blocking that record for good and giving
			// nobody a way to clear it. Close the row on the way past, then let the refusal travel.
			log.warn("Queueing the {} request for target {} failed: {}", operation, targetId, e.getMessage());
			closeUnqueuedRow(profile, saved, e.getMessage());
			throw e;
		}

		if (!ResponseCodes.SUCCESS.equalsIgnoreCase(actionResponse.getResponseCode())) {
			// The same hazard by the other route: a refusal returned rather than thrown (forbidden,
			// invalid participant, ...) must not leave the row looking like work awaiting a checker.
			closeUnqueuedRow(profile, saved, actionResponse.getResponseDescription());
			return actionResponse;
		}

		notifyApprovers(profile, saved, queuedAction);

		var event = AuditEvent.builder()
				.action(profile.requested())
				.result(AuditResult.SUCCESS)
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(saved.getId())
				.build();
		event.with("operation", operation);
		event.with("clientId", saved.getClientId());
		event.with("clientName", saved.getClientName());
		event.with("targetId", saved.getTargetId());
		event.with("displayName", saved.getDisplayName());
		auditEventPublisher.publish(event);

		return ActionResponseDto.builder()
				.resourceId(saved.getId())
				.responseCode(ResponseCodes.TRAN_PENDING_AUTHORIZATION)
				.twoFactorAuthEnabled(actionResponse.isTwoFactorAuthEnabled())
				.responseDescription("Submitted for approval — it takes effect once another officer approves it.")
				.build();
	}

	/** Names the operation already holding the record, so the maker knows what to go and look for. */
	private static String alreadyPending(BackOfficeOperation blocking) {

		// "A request to change client details", never "A update client details request": every label is
		// a verb phrase, so it reads as an infinitive and the article never has to agree with it — and it
		// is the label the queue shows, so the maker knows what to look for.
		return String.format("A request to %s is already awaiting approval for this record — wait for it to be "
				+ "decided or cancelled", lowerFirst(blocking.label()));
	}

	/**
	 * Closes a row whose action never made it onto the queue. A row left at pending with nothing to
	 * decide it is work nobody can approve and nobody can withdraw, and it holds the one-in-flight
	 * guard against that record indefinitely.
	 */
	private void closeUnqueuedRow(OperationProfile profile, BackOfficeChangeRequest request, String reason) {

		request.setStatus(BackOfficeChangeRequestStatus.REJECTED);
		request.setFailureMessage(reason);
		put(request);
		auditDenied(profile, request, reason);
	}

	/**
	 * Records a capture that was refused before it ever became work. Published as its own event
	 * because a refusal leaves no row a reader can later find — without this, an operator repeatedly
	 * turned away at the door is invisible, which is exactly the pattern worth being able to see.
	 */
	private void auditDenied(OperationProfile profile, BackOfficeChangeRequest request, String reason) {

		var event = AuditEvent.builder()
				.action(profile.requested())
				.result(AuditResult.DENIED)
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(request.getId())
				.failureReason(reason)
				.build();
		event.with("operation", request.getOperation());
		event.with("clientId", request.getClientId());
		event.with("targetId", request.getTargetId());
		event.with("displayName", request.getDisplayName());
		auditEventPublisher.publish(event);
	}

	/**
	 * With dual control OFF there is no second officer, so the capture authority the URL demands is
	 * not a control at all — every role that used to hold ANY one of the old manage permissions is
	 * granted it in the deploy window. Off is meant to behave exactly as the build before this gate
	 * did, so the operation's original permission is still required to apply the change. ON, the
	 * capture authority is enough: the checker is the control. ROLE_ADMIN passes as it did then.
	 */
	private void requireLegacyAuthority(OperationProfile profile, BackOfficeChangeRequest request,
	                                    ParticipantType targetType) throws ValidationException {

		var required = request.getOperation().legacyPermission(targetType);
		if (WebUtil.hasPermission("ROLE_ADMIN") || WebUtil.hasPermission(required.name())) {
			return;
		}
		var refusal = String.format("%s needs the '%s' permission", request.getOperation().label(),
				required.getDescription());
		auditDenied(profile, request, refusal);
		throw new ValidationException(refusal);
	}

	/**
	 * The no-approval path. The request row is never persisted — with nothing to decide there is
	 * nothing to queue, and a row that was never pending would only clutter the checker's history.
	 * The handler still runs, so the change is applied by exactly the same code either way.
	 */
	private ActionResponseDto applyDirectly(OperationProfile profile, BackOfficeChangeHandler handler,
	                                        BackOfficeChangeRequest request) throws ValidationException {

		// Read before the change: a removed account or a replaced email cannot be read afterwards.
		var notices = clientNotices.prepare(request);
		var affectedId = handler.execute(request);

		var event = AuditEvent.builder()
				.action(profile.completed())
				.result(AuditResult.SUCCESS)
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(affectedId)
				.build();
		event.with("operation", request.getOperation());
		event.with("clientId", request.getClientId());
		event.with("displayName", request.getDisplayName());
		event.with("approvalRequired", false);
		auditEventPublisher.publish(event);

		clientNotices.sendAfterCommit(notices);

		return ActionResponseDto.builder()
				.resourceId(affectedId)
				.responseCode(ResponseCodes.SUCCESS)
				.responseDescription("The change has been applied.")
				.build();
	}

	@Override
	public ActionResponseDto initiateApproval(String requestId) throws ValidationException {

		var request = getRequest(requestId);

		if (BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION != request.getStatus()) {
			throw new ValidationException("The request is no longer eligible for approval");
		}

		var queuedAction = actionService.getActionByResource(request.getId(), WebUtil.getParticipantId())
				.orElseThrow(() -> new ValidationException("Failed to locate the linked approval action"));

		return authorizationService.initiateActionApproval(queuedAction);
	}

	// NOT_SUPPORTED for the same reason as the STP actions: authorizeAction commits the checker's
	// decision in its own short transaction, and the handler then runs OUTSIDE any transaction of
	// ours. A handler failing on a database constraint marks its own transaction rollback-only, and
	// under shared propagation that verdict would take the catch block's FAILED write down with it —
	// so the checker sees a 500, the row stays pending, and the one-in-flight guard silently blocks
	// that record for good. Outside a shared transaction the FAILED write commits on its own.
	@Override
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public BackOfficeChangeRequest processApproval(ActionApprovalRequest request) {

		return approvalDelegator.process(request, new ApprovalFlowHooks());
	}

	@Override
	@SneakyThrows
	public BackOfficeChangeRequest cancel(String requestId) {

		var request = getRequest(requestId);

		if (BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION != request.getStatus()) {
			throw new ValidationException("The request is no longer eligible for cancellation");
		}

		// Only the maker withdraws their own request (admin break-glass aside) — cancel shares the
		// capture authority, and without this check any maker could clear a colleague's queue.
		if (!request.getCreatedBy().equalsIgnoreCase(WebUtil.getUserId())
				&& !WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_ADMIN))) {
			throw new ValidationException("Only the user who captured the request can cancel it");
		}

		// The request row alone is not proof that nothing is in flight: an approver's vote commits
		// before the handler runs, so during that window the row still reads pending while the change
		// is already being applied. Cancelling then would flip a committed approval to CANCELLED and
		// race the handler's own write. An absent action is left permissive — with nothing queued, no
		// approval can land, so the orphaned row is safe to close.
		var queuedAction = actionService.getActionByResource(request.getId(), WebUtil.getParticipantId());
		if (queuedAction.isPresent() && !CANCELLABLE_ACTION_STATUSES.contains(queuedAction.get().getStatus())) {
			throw new ValidationException("This request has already been decided and is being applied — "
					+ "it can no longer be cancelled");
		}

		// Invalidate the queued action FIRST so a stale approval cannot land mid-cancel.
		queuedAction.ifPresent(action -> {
			action.setStatus(ActionStatus.CANCELLED);
			actionService.put(action);
		});

		request.setStatus(BackOfficeChangeRequestStatus.CANCELLED);
		request.setProcessed(LocalDateTime.now());
		var cancelled = put(request);

		var event = AuditEvent.builder()
				.action(profile(request.getOperation()).cancelled())
				.result(AuditResult.SUCCESS)
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(request.getId())
				.build();
		event.with("operation", request.getOperation());
		event.with("clientId", request.getClientId());
		event.with("displayName", request.getDisplayName());
		auditEventPublisher.publish(event);

		return cancelled;
	}

	@Override
	@Transactional(readOnly = true)
	public Page<BackOfficeChangeRequest> getQueue(BackOfficeChangeRequestStatus status, String clientId,
	                                              String search, LocalDate from, LocalDate to,
	                                              Pageable pageable) {

		var scope = departmentScope();
		// Blank is not a filter. An empty query parameter would otherwise match no client at all and
		// hand the checker an empty queue with nothing on screen explaining why.
		var client = clientId == null || clientId.isBlank() ? null : clientId;
		var term = QueryFilters.likeTerm(search);
		var sorted = sortedOldestFirstWhenOpen(status, pageable);

		return scope == null
				? repository.searchQueue(status, client, term,
						QueryFilters.startOfDay(from), QueryFilters.dayAfter(to), sorted)
				: repository.searchQueueForGroup(scope, status, client, term,
						QueryFilters.startOfDay(from), QueryFilters.dayAfter(to), sorted);
	}

	/**
	 * Oldest first while looking at the OPEN queue, newest first for anything else.
	 *
	 * <p>Oldest-first is a fairness rule rather than a display preference: newest-first buries the
	 * request that has been waiting longest under everything captured since, and the whole point of a
	 * queue is that waiting gets you closer to the front. History is the opposite question — "what
	 * happened recently" — so it reads newest first.
	 *
	 * <p>Applied as a Pageable sort so ONE query serves both, rather than a second finder that could
	 * drift from the first the next time a filter is added.
	 */
	private static Pageable sortedOldestFirstWhenOpen(BackOfficeChangeRequestStatus status, Pageable pageable) {

		var direction = status == BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION
				? Sort.Direction.ASC
				: Sort.Direction.DESC;

		return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
				Sort.by(direction, "created"));
	}

	@Override
	@Transactional(readOnly = true)
	public long countPending() {

		var scope = departmentScope();
		return scope == null
				? repository.countByStatus(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION)
				: repository.countQueueForGroup(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, scope);
	}

	@Override
	@Transactional(readOnly = true)
	public long countFailed() {

		// UNSCOPED on purpose, where countPending() above is department-scoped, and the difference is
		// not an oversight to tidy away.
		//
		// A pending request IS somebody's queue: scoping it answers "what may I decide", which is
		// exactly what a checker needs and exactly what the engine will honour. A request that was
		// approved and then failed to apply is nobody's queue any more — the maker captured it, a
		// checker signed it, and neither is being asked for anything further. What is left is a client
		// record the bank believes it changed and did not. Scoped, that fact would be visible only to
		// the department the maker happened to belong to, and would go unseen for as long as nobody
		// from that team looked; unscoped, whoever notices can act on it.
		//
		// WINDOWED, because FAILED is terminal and nothing ever clears it. The remedy is for the maker
		// to capture the change again, which writes a NEW row and leaves this one failed for ever — so
		// an all-time count only ever climbs, and a chip that has read "7 not applied" for six months
		// is a chip nobody looks at. The window makes it an alarm about what just happened rather than
		// a lifetime tally. ⚠️ The trade: a failure nobody dealt with within the window stops being
		// announced. Whoever surfaces this number must SAY the window (see the chip and card copy), or
		// the screen is quietly answering a different question from the one it appears to answer.
		//
		// ⚠️ A "later capture clears the earlier failure" rule was considered instead and REJECTED: it
		// cannot work while the kill switch is off, because submit() then applies the change inline
		// and writes NO row at all — so nothing would ever supersede a failure recorded before the
		// switch was thrown, and the alarm could never be cleared by doing the work.
		return repository.countByStatusAndProcessedAfter(BackOfficeChangeRequestStatus.FAILED,
				failedSince());
	}

	@Override
	@Transactional(readOnly = true)
	public List<BackOfficeChangeRequestDto> getOpenAndFailedForClient(String clientId) {

		if (clientId == null || clientId.isBlank()) {
			return List.of();
		}
		// The SAME cutoff the count uses, so a client's badge and the queue's attention chip answer
		// the same question over the same period. Only the FAILED half is windowed by the query; a
		// request still waiting for a checker is live work however long it has been there.
		return toDtos(repository.findOutstandingForClient(clientId, failedSince()));
	}

	/**
	 * The one cutoff both failure surfaces read. A single helper rather than the expression twice:
	 * two copies drift, and a badge that disagreed with the chip counting the same thing would be
	 * worse than neither.
	 */
	private static LocalDateTime failedSince() {

		return LocalDateTime.now().minusDays(FAILED_LOOKBACK_DAYS);
	}

	@Override
	@Transactional(readOnly = true)
	@SneakyThrows
	public BackOfficeChangeRequest getRequest(String requestId) {

		return get(requestId).orElseThrow(() -> new ValidationException("Failed to locate the linked request"));
	}

	@Override
	@Transactional(readOnly = true)
	public BackOfficeChangeRequestDto toDto(BackOfficeChangeRequest request) {

		var dto = mapper.toDto(request, fullNameOf(request.getCreatedBy()));

		// So the request page can link BACK to the client. A checker deciding "change client details"
		// often wants to look at the client first, and without this the only route is to remember the
		// name, leave, and search for it. Corporates and individuals live under different paths, so
		// the browser cannot build the link from the id alone.
		//
		// Resolved for a SINGLE request only — one extra lookup on a page that already loads one row.
		// toDtos deliberately does not do this: it would be a participant lookup per queue row.
		if (request.getClientId() != null) {
			participantService.get(request.getClientId())
					.filter(participant -> participant.getParticipantType() != null)
					.ifPresent(participant -> dto.setClientType(participant.getParticipantType().name()));
		}
		return dto;
	}

	@Override
	@Transactional(readOnly = true)
	public List<BackOfficeChangeRequestDto> toDtos(List<BackOfficeChangeRequest> requests) {

		if (CollectionUtils.isEmpty(requests)) {
			return List.of();
		}

		// One lookup for the whole page. Resolving the maker's name row by row is a query per row on
		// the busiest read in this subsystem, and nothing caches it — a queue of fifty is fifty
		// round trips to render one screen.
		var makerIds = requests.stream()
				.map(BackOfficeChangeRequest::getCreatedBy)
				.filter(Objects::nonNull)
				.collect(Collectors.toSet());

		Map<String, String> namesById = userService.getRepository().findAllById(makerIds).stream()
				.collect(Collectors.toMap(User::getId,
						user -> String.format("%s %s", user.getFirstName(), user.getLastName()).trim()));

		return requests.stream()
				// A maker whose account has since gone leaves their id showing rather than a blank
				// column — the queue must still say who captured the work.
				.map(request -> mapper.toDto(request,
						namesById.getOrDefault(request.getCreatedBy(), request.getCreatedBy())))
				.toList();
	}

	/**
	 * What to tell the officer about a change that would not apply.
	 *
	 * <p>A {@link ValidationException} is a message somebody wrote FOR a person — "the username is
	 * already taken" — so it is repeated verbatim. Anything else is an unplanned failure whose message
	 * is written for a developer and may name internals, so it is replaced by the neutral sentence.
	 *
	 * <p>⚠️ The cause chain is walked, and that is the whole point of this method rather than an
	 * {@code instanceof} at the catch. The handlers reach the client services through Spring proxies,
	 * and a checked exception crossing a CGLIB proxy comes back wrapped in an
	 * {@code UndeclaredThrowableException} whose own message is NULL. A bare {@code instanceof} sees
	 * the wrapper, not the exception, so EVERY validation failure was recorded as the generic sentence
	 * — telling the officer to capture it again "once the problem is understood" while withholding the
	 * one sentence that explains it, and logging {@code could not be applied: null} beside it.
	 */
	private String explain(Throwable failure) {

		for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
			if (cause instanceof ValidationException && cause.getMessage() != null
					&& !cause.getMessage().isBlank()) {
				return cause.getMessage();
			}
			// A cause that points at itself would spin here; the JDK allows it.
			if (cause.getCause() == cause) {
				break;
			}
		}
		return EXECUTION_FAILED;
	}

	/**
	 * The department to narrow the queue to, or null for "show everything".
	 *
	 * <p>MIRRORS the engine's own department segregation rule condition for condition, because the
	 * queue must promise exactly what approval will honour — a checker shown work they are then
	 * refused is the failure this queue exists to prevent:
	 * <ul>
	 *   <li>segregation off → no scoping;</li>
	 *   <li>viewer holds no approve authority → no scoping, the rule never applies to them and a
	 *       read-only officer is entitled to see the whole outstanding picture. An administrator
	 *       counts as approve authority here for the same reason they do there;</li>
	 *   <li>viewer has no department → no scoping (they are never refused).</li>
	 * </ul>
	 * Requests with a null groupId stay visible in every case — the query keeps them deliberately.
	 */
	private String departmentScope() {

		boolean mayApprove = WebUtil.hasPermission(String.valueOf(SystemPermission.ONBOARDING_APPROVE))
				|| WebUtil.hasPermission(String.valueOf(SystemPermission.CLIENT_MAINTAIN_APPROVE))
				|| WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_ADMIN));

		if (!systemSettingService.isDepartmentSegregationEnabled() || !mayApprove) {
			return null;
		}
		return WebUtil.getGroupId();
	}

	/** Variance points for {@link ApprovalDelegator} — the flow order lives there. */
	private final class ApprovalFlowHooks
			implements ApprovalDelegator.Hooks<BackOfficeChangeRequest, BackOfficeChangeRequest> {

		@Override
		@SneakyThrows
		public Optional<QueuedAction> resolveAction(ActionApprovalRequest request) {

			if (request.getStatus() == ApprovalStatus.REJECTED) {
				return actionService.getActionByResource(request.getResourceId(), WebUtil.getParticipantId());
			}
			// Throws on a miss — preserves the strict approve-path contract.
			return Optional.of(actionService.getAndValidateAction(request.getActionId(), WebUtil.getParticipantId()));
		}

		@Override
		public Optional<BackOfficeChangeRequest> loadResource(QueuedAction action, ActionApprovalRequest request) {

			return get(action.getResourceId());
		}

		@Override
		public boolean isEligible(BackOfficeChangeRequest request) {

			return request.getStatus() == BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION;
		}

		@Override
		@SneakyThrows
		public BackOfficeChangeRequest actionNotFound(ActionApprovalRequest request) {

			throw new ValidationException("Approval action not found");
		}

		@Override
		@SneakyThrows
		public BackOfficeChangeRequest resourceNotFound(QueuedAction action) {

			throw new ValidationException("Change request not found");
		}

		@Override
		@SneakyThrows
		public BackOfficeChangeRequest notEligible(BackOfficeChangeRequest request) {

			throw new ValidationException("The request is no longer eligible for approval");
		}

		@Override
		public BackOfficeChangeRequest approved(BackOfficeChangeRequest request, ActionApprovalRequest approval,
		                                        ActionResponseDto authResponse) {

			var profile = profile(request.getOperation());
			request.setProcessed(LocalDateTime.now());
			// Recorded before the handler runs: the decision stands whether or not the change applies.
			request.setApprovedBy(WebUtil.prependCurrentUser(request.getApprovedBy()));

			// The approval itself is already committed and audited by the delegator — whatever the
			// handler does next, the DECISION stands and the queued action is consumed. Catch the
			// failure HERE: the maker captures a fresh request; nothing may rethrow and disturb the
			// recorded approval.
			try {
				var handler = handler(request.getOperation());

				// The target may have moved while the request waited. Applying a stale capture would
				// silently undo whoever changed it — refuse and let the maker look again.
				var current = handler.snapshot(request);
				if (request.getBeforeSnapshot() != null && !Objects.equals(request.getBeforeSnapshot(), current)) {
					throw new ValidationException(TARGET_MOVED);
				}

				// The client's email is worked out from the record as it stands now and sent only once the
				// change commits — last in this block, so a change that ends FAILED tells the client nothing.
				var notices = clientNotices.prepare(request);
				var affectedId = handler.execute(request);

				request.setStatus(BackOfficeChangeRequestStatus.COMPLETED);
				request.setCreatedResourceId(affectedId);
				put(request);

				var event = AuditEvent.builder()
						.action(profile.completed())
						.result(AuditResult.SUCCESS)
						.resourceType(AUDIT_RESOURCE_TYPE)
						.resourceId(request.getId())
						.build();
				event.with("operation", request.getOperation());
				event.with("clientId", request.getClientId());
				event.with("displayName", request.getDisplayName());
				event.with("affectedId", affectedId);
				// The services the handler calls stamp the CHECKER as the actor — they run on this
				// thread and know nothing of the capture — so the maker is recorded here explicitly.
				// Without it, answering "who asked for this user to exist?" means correlating audit
				// records by timestamp, which is exactly the archaeology the trail exists to avoid.
				event.with("capturedBy", request.getCreatedBy());
				event.with("capturedByName", fullNameOf(request.getCreatedBy()));
				auditEventPublisher.publish(event);

				clientNotices.sendAfterCommit(notices);

			} catch (Exception e) {
				var explained = explain(e);
				log.error("Approved {} request {} could not be applied: {}", profile.family(), request.getId(),
						explained, e);

				request.setStatus(BackOfficeChangeRequestStatus.FAILED);
				request.setFailureMessage(explained);
				put(request);

				var event = AuditEvent.builder()
						.action(profile.failed())
						.result(AuditResult.FAILURE)
						.resourceType(AUDIT_RESOURCE_TYPE)
						.resourceId(request.getId())
						.failureReason(request.getFailureMessage())
						.build();
				event.with("operation", request.getOperation());
				event.with("clientId", request.getClientId());
				event.with("displayName", request.getDisplayName());
				auditEventPublisher.publish(event);
			}

			if (request.getStatus() == BackOfficeChangeRequestStatus.COMPLETED) {
				notifyMaker(request, "Approved");
			} else {
				// The maker alone hearing about a failure is a failure that waits for their return from
				// leave. Every holder of the approve permission is told as well — no department scoping,
				// because a change that was approved and then not applied is nobody's queue any more.
				notifyMaker(request, "Approved But Not Applied");
				notifyApproversOfFailure(profile, request);
			}
			return request;
		}

		@Override
		public BackOfficeChangeRequest partiallyApproved(BackOfficeChangeRequest request,
		                                                 ActionResponseDto authResponse) {

			// First vote under a multi-approver mandate: still pending, nothing to change locally — the
			// delegator has already recorded the decision.
			return request;
		}

		@Override
		public BackOfficeChangeRequest rejected(BackOfficeChangeRequest request, ActionApprovalRequest approval,
		                                        ActionResponseDto authResponse) {

			request.setStatus(BackOfficeChangeRequestStatus.REJECTED);
			request.setRejectedReason(approval.getMessage());
			request.setRejectedBy(WebUtil.prependCurrentUser(request.getRejectedBy()));
			request.setProcessed(LocalDateTime.now());
			put(request);

			// Tell the maker straight away, with the reason — their capture is dead and the client's
			// record still needs whatever it needed.
			userService.get(request.getCreatedBy()).ifPresent(maker ->
					notificationService.sendEmail(new String[]{maker.getEmail()},
							String.format("Your Client Change Has Been Rejected | %s", WebUtil.getParticipantName()),
							ServiceUtils.getBackOfficeChangeRejectedEmailNotification(request,
									fullNameOf(maker), WebUtil.getUserFullName()), true));

			return request;
		}

		@Override
		@SneakyThrows
		public BackOfficeChangeRequest unhandled(ActionResponseDto authResponse) {

			throw new ValidationException(authResponse.getResponseDescription());
		}
	}

	// Approvers scoped to the maker's department when segregation is on — mirrors the engine's own
	// rule so notify and approve agree.
	private void notifyApprovers(OperationProfile profile, BackOfficeChangeRequest request,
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
			// Loud, not fatal: the request still sits in the queue, but nobody was told it is there.
			log.warn("{} request {} captured but NO holders of {} to notify", profile.family(), request.getId(),
					profile.approvePermission());
			return;
		}

		var approverEmails = approvers.stream().map(User::getEmail).toArray(String[]::new);
		// Same shape as every other approval subject in the app ("Beneficiary Approval Needed | …");
		// the operation itself is the first line of the body.
		var subject = String.format("Client Change Approval Needed | %s [%s]",
				WebUtil.getParticipantName(),
				org.apache.commons.lang3.StringUtils.substring(queuedAction.getId(), 0, 4));
		notificationService.sendEmail(approverEmails, subject,
				ServiceUtils.getBackOfficeChangeApprovalRequiredEmailNotification(request,
						WebUtil.getUserFullName()), true);
	}

	/** The maker learns the outcome of their own capture without having to watch the queue. */
	private void notifyMaker(BackOfficeChangeRequest request, String outcome) {

		userService.get(request.getCreatedBy()).ifPresent(maker ->
				notificationService.sendEmail(new String[]{maker.getEmail()},
						String.format("Your Client Change Has Been %s | %s", outcome, WebUtil.getParticipantName()),
						ServiceUtils.getBackOfficeChangeOutcomeEmailNotification(request,
								fullNameOf(maker), WebUtil.getUserFullName()), true));
	}

	/** Addressed to the approvers — a copy of the maker's notice would tell them about a change "you initiated". */
	private void notifyApproversOfFailure(OperationProfile profile, BackOfficeChangeRequest request) {

		var approvers = userService.getClientUsersByPermission(WebUtil.getParticipantId(), profile.approvePermission());
		if (CollectionUtils.isEmpty(approvers)) {
			return;
		}
		notificationService.sendEmail(approvers.stream().map(User::getEmail).toArray(String[]::new),
				String.format("Client Change Approved But Not Applied | %s", WebUtil.getParticipantName()),
				ServiceUtils.getBackOfficeChangeNotAppliedEmailNotification(request,
						fullNameOf(request.getCreatedBy()), WebUtil.getUserFullName()), true);
	}

	@SneakyThrows
	private BackOfficeChangeHandler handler(BackOfficeOperation operation) {

		var handler = handlers.get(operation);
		if (handler == null) {
			// Unreachable while the registry test holds; loud rather than a null dereference if it ever is.
			log.error("No handler bean registered for back office operation [{}]", operation);
			throw new ValidationException("That change cannot be processed — no handler is configured for it");
		}
		return handler;
	}

	/** The payload IS the request, so a serialisation surprise must refuse the capture, not lose it. */
	@SneakyThrows
	private String serialise(Object payload) {

		if (payload == null) {
			return null;
		}
		try {
			return objectMapper.writeValueAsString(payload);
		} catch (Exception e) {
			log.error("Failed to serialise a captured change of type {}", payload.getClass(), e);
			throw new ValidationException("The captured details could not be processed");
		}
	}

	/** The name the queue shows for the maker — a person, not a UUID. */
	private String fullNameOf(String userId) {

		return userService.get(userId).map(this::fullNameOf).orElse(userId);
	}

	private String fullNameOf(User user) {

		return String.format("%s %s", user.getFirstName(), user.getLastName()).trim();
	}

	/** "Add a corporate user" becomes "add a corporate user", so a label can sit mid-sentence. */
	private static String lowerFirst(String label) {

		return label.isEmpty() ? label : Character.toLowerCase(label.charAt(0)) + label.substring(1);
	}

	@Override
	public JpaCrudRepository<BackOfficeChangeRequest> getRepository() {

		return repository;
	}
}
