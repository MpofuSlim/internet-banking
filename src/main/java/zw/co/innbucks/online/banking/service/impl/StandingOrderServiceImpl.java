package zw.co.innbucks.online.banking.service.impl;

import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.cp.lock.FencedLock;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.StandingOrderExecutionSummary;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.RecurringFrequency;
import zw.co.innbucks.online.banking.domain.enums.StandingOrderStatus;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.StandingOrder;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.repository.StandingOrderRepository;
import zw.co.innbucks.online.banking.repository.TransactionRepository;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.StandingOrderService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.util.AccountNumbers;
import zw.co.innbucks.online.banking.util.ResponseCodes;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static zw.co.innbucks.online.banking.util.ServiceUtils.escapeLikeWildcards;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getStandingOrderActivatedEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getStandingOrderApprovalRequiredEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getStandingOrderAutoPausedEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getStandingOrderCompletedEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getStandingOrderExecutionFailureEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getStandingOrderExecutionRetryEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getStandingOrderRejectedEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.mapTransferType;

@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class StandingOrderServiceImpl extends AbstractJpaCrudService<StandingOrder>
		implements StandingOrderService {

	private static final ZoneId  HARARE                = ZoneId.of("Africa/Harare");

	/** Every audit record about a standing order names it the same way. */
	private static final String AUDIT_RESOURCE_TYPE = "StandingOrder";

	private static final List<StandingOrderStatus> ACTIVE_STATUSES = List.of(
			StandingOrderStatus.ACTIVE, StandingOrderStatus.RETRYING);

	final StandingOrderRepository    repository;
	final TransactionRepository      transactionRepository;
	final UserService                userService;
	final ActionService              actionService;
	final ParticipantService         participantService;
	final ClientFeatureService       clientFeatureService;
	final ClientAccountService       clientAccountService;
	final NotificationService        notificationService;
	final AuthorizationService       authorizationService;
	final TransactionService         transactionService;
	final HazelcastInstance          hazelcastInstance;
	final ServiceConfig              serviceConfig;
	final TransactionTemplate        transactionTemplate;
	final ApprovalDelegator          approvalDelegator;
	final AuditEventPublisher        auditEventPublisher;
	final SystemSettingService       systemSettingService;

	// REQUIRES_NEW template so the direct-execution transaction commits before it is dispatched (see
	// executeOrderLocked). Built lazily from the injected template's manager rather than a @Bean /
	// @PostConstruct, so unit tests that construct the service directly get it too.
	private volatile TransactionTemplate requireNewTransactionTemplate;

	@Override
	@SneakyThrows
	public ActionResponseDto initiate(StandingOrder order) {

		if (!WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION))) {
			throw new ValidationException("You do not have permission to create standing orders");
		}

		var participant = participantService.get(WebUtil.getParticipantId())
				.orElseThrow(() -> new ValidationException("Invalid participant"));

		// Server-side half of the client feature matrix — hiding the nav is not security, since every
		// client user holds the same ROLE_CLIENT authorities whatever their type.
		//
		// SCOPE, DELIBERATE: this gates SETUP only. Withdrawing the feature stops NEW standing orders; it
		// does NOT stop orders the client already has — the scheduler keeps executing those. Cancelling a
		// live recurring payment is a money decision for the client or back office to take explicitly, not
		// a side effect of an admin toggle. Consequence to keep in mind: an existing order keeps debiting
		// while its page is hidden, so withdraw the feature only after the client's orders are dealt with.
		if (!clientFeatureService.isEnabled(ClientFeature.STANDING_ORDERS, participant)) {
			throw new ValidationException("Standing orders are not available on this profile");
		}

		// Every occurrence is built from this order and saved directly (buildTransactionFromTemplate),
		// never through the transfer form's validation — so the destination is judged HERE, once, or a
		// spreadsheet-mangled account would be paid to month after month.
		order.setBeneficiaryAccount(AccountNumbers.normalize(order.getBeneficiaryAccount()));
		var accountDefect = AccountNumbers.defect(order.getBeneficiaryAccount(), AccountNumbers.Source.FORM);
		if (accountDefect.isPresent()) {
			throw new ValidationException("Beneficiary account " + accountDefect.get());
		}

		validateSchedule(order);

		order.setNextExecutionDate(order.getStartDate());
		order.setNextMonthlyDate(order.getStartDate());
		order.setExecutionDay(computeExecutionDay(order));
		order = post(order);

		var queuedAction = QueuedAction.builder()
				.action(Action.STANDING_ORDER)
				.status(ActionStatus.PENDING)
				.createdBy(WebUtil.getUserId())
				.clientId(participant.getId())
				.resourceId(order.getId())
				.build();

		// Tier-by-amount: the order moves order.amount each run, so the SETUP approval routes
		// through the tier that amount belongs to. Without this, setup was an amount-less
		// action (tier 1) — and with per-execution approval OFF, setup is the ONLY approval,
		// so a tier-1 approver could authorise an arbitrarily large recurring payment.
		var actionResponse = authorizationService.initiateAction(queuedAction,
				order.getAmount(), order.getCurrency());

		if (!"00".equalsIgnoreCase(actionResponse.getResponseCode())) {
			order.setStatus(StandingOrderStatus.CANCELLED);
			put(order);
			return actionResponse;
		}

		// Recorded here, BEFORE the SIMPLE branch dispatches it for approval — otherwise a directly
		// approved order would appear in the trail as approved by someone who never set it up.
		auditEventPublisher.publishSuccess(AuditAction.STANDING_ORDER_INITIATED, AUDIT_RESOURCE_TYPE,
				order.getId(), standingOrderDetails(order));

		// Per-execution approval ON: standing order activates on client's own 2FA only;
		// per-execution approvers will be invoked at each monthly run.
		// Per-execution approval OFF: route through the participant's actual AuthType.
		AuthType effectiveAuthType = order.isRequireAuthPerExecution()
				? AuthType.SIMPLE
				: participant.getAuthType();

		if (effectiveAuthType == AuthType.SIMPLE) {
			return authorizationService.initiateActionApproval(queuedAction);
		}

		notifyApprovers(order, participant.getName(), queuedAction.getId());

		return ActionResponseDto.builder()
				.resourceId(order.getId())
				.responseCode(ResponseCodes.TRAN_PENDING_AUTHORIZATION)
				.twoFactorAuthEnabled(actionResponse.isTwoFactorAuthEnabled())
				.responseDescription("Standing order initiated and pending authorization from another user.")
				.build();
	}

	@Override
	@SneakyThrows
	public StandingOrder processApproval(ActionApprovalRequest request) {

		if (!WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION))) {
			throw new ValidationException("You do not have permission to approve standing orders");
		}

		return approvalDelegator.process(request, new ApprovalFlowHooks());
	}

	/** Variance points for {@link ApprovalDelegator} — the flow order lives there. */
	private final class ApprovalFlowHooks implements ApprovalDelegator.Hooks<StandingOrder, StandingOrder> {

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
		public Optional<StandingOrder> loadResource(QueuedAction action, ActionApprovalRequest request) {
			return repository.findFirstByIdAndClientId(action.getResourceId(), WebUtil.getParticipantId());
		}

		@Override
		public boolean isEligible(StandingOrder order) {
			return order.getStatus() == StandingOrderStatus.INITIATED
					|| order.getStatus() == StandingOrderStatus.PARTIALLY_APPROVED;
		}

		@Override
		@SneakyThrows
		public StandingOrder actionNotFound(ActionApprovalRequest request) {
			throw new ValidationException("Approval action not found");
		}

		@Override
		@SneakyThrows
		public StandingOrder resourceNotFound(QueuedAction action) {
			throw new ValidationException("Standing order not found");
		}

		@Override
		@SneakyThrows
		public StandingOrder notEligible(StandingOrder order) {
			throw new ValidationException("Standing order is no longer eligible for approval");
		}

		@Override
		public StandingOrder approved(StandingOrder order, ActionApprovalRequest request,
		                              ActionResponseDto authResponse) {
			order.setApprovedBy(WebUtil.prependCurrentUser(order.getApprovedBy()));
			order.setStatus(StandingOrderStatus.ACTIVE);
			put(order);
			notifyInitiator(order, "Your Standing Order Is Active",
					getStandingOrderActivatedEmailNotification(order));
			return order;
		}

		@Override
		public StandingOrder partiallyApproved(StandingOrder order, ActionResponseDto authResponse) {
			order.setApprovedBy(WebUtil.prependCurrentUser(order.getApprovedBy()));
			order.setStatus(StandingOrderStatus.PARTIALLY_APPROVED);
			put(order);
			return order;
		}

		@Override
		public StandingOrder rejected(StandingOrder order, ActionApprovalRequest request,
		                              ActionResponseDto authResponse) {
			order.setRejectedBy(WebUtil.prependCurrentUser(order.getRejectedBy()));
			order.setRejectedReason(request.getMessage());
			order.setStatus(StandingOrderStatus.REJECTED);
			put(order);
			notifyInitiator(order, "Your Standing Order Has Been Rejected",
					getStandingOrderRejectedEmailNotification(order));
			return order;
		}

		@Override
		@SneakyThrows
		public StandingOrder unhandled(ActionResponseDto authResponse) {
			throw new ValidationException(authResponse.getResponseDescription());
		}
	}

	@Override
	@SneakyThrows
	public void cancel(String orderId) {

		StandingOrder order = repository.findFirstByIdAndClientId(orderId, WebUtil.getParticipantId())
				.orElseThrow(() -> new ValidationException("Standing order not found"));

		var allowed = List.of(StandingOrderStatus.INITIATED,
				StandingOrderStatus.ACTIVE,
				StandingOrderStatus.PAUSED,
				StandingOrderStatus.RETRYING);
		if (!allowed.contains(order.getStatus())) {
			throw new ValidationException("Standing order is no longer eligible for cancellation");
		}

		assertInitiator(order);

		order.setStatus(StandingOrderStatus.CANCELLED);
		order.setCancelledBy(WebUtil.getUserFullName());
		order.setNextExecutionDate(null);
		put(order);

		actionService.getActionByResource(orderId, WebUtil.getParticipantId())
				.ifPresent(action -> {
					action.setStatus(ActionStatus.CANCELLED);
					actionService.put(action);
				});

		auditEventPublisher.publishSuccess(AuditAction.STANDING_ORDER_CANCELLED, AUDIT_RESOURCE_TYPE,
				order.getId(), standingOrderDetails(order));
	}

	/**
	 * What a reader needs to recognise the order without opening it: what it pays, to whom, how often.
	 * The sanitizer masks the account numbers down to their last four digits on the way in.
	 */
	private java.util.Map<String, Object> standingOrderDetails(StandingOrder order) {

		var details = new java.util.HashMap<String, Object>();
		details.put("amount", order.getAmount());
		details.put("currency", order.getCurrency());
		details.put("frequency", order.getFrequency());
		details.put("extendedType", order.getExtendedType());
		details.put("sourceAccount", order.getSourceAccount());
		details.put("beneficiaryAccount", order.getBeneficiaryAccount());
		details.put("beneficiaryName", order.getBeneficiaryName());
		details.put("startDate", order.getStartDate());
		details.put("endDate", order.getEndDate());
		details.put("requireAuthPerExecution", order.isRequireAuthPerExecution());
		return details;
	}

	@Override
	@SneakyThrows
	public void pause(String orderId) {

		StandingOrder order = repository.findFirstByIdAndClientId(orderId, WebUtil.getParticipantId())
				.orElseThrow(() -> new ValidationException("Standing order not found"));

		if (order.getStatus() != StandingOrderStatus.ACTIVE
				&& order.getStatus() != StandingOrderStatus.RETRYING) {
			throw new ValidationException("Only active or retrying standing orders can be paused");
		}
		assertInitiator(order);

		order.setStatus(StandingOrderStatus.PAUSED);
		put(order);
	}

	@Override
	@SneakyThrows
	public void resume(String orderId) {

		StandingOrder order = repository.findFirstByIdAndClientId(orderId, WebUtil.getParticipantId())
				.orElseThrow(() -> new ValidationException("Standing order not found"));

		if (order.getStatus() != StandingOrderStatus.PAUSED) {
			throw new ValidationException("Only paused standing orders can be resumed");
		}
		assertInitiator(order);

		// If the canonical monthly date elapsed during the pause, advance it forward
		// so we don't fire stale occurrences in a single tick.
		LocalDate today = today();
		if (order.getNextMonthlyDate() != null && order.getNextMonthlyDate().isBefore(today)) {
			while (order.getNextMonthlyDate().isBefore(today)) {
				order.setNextMonthlyDate(order.getNextMonthlyDate().plusMonths(1));
			}
			order.setNextExecutionDate(order.getNextMonthlyDate());
		}

		order.setConsecutiveFailures(0);
		boolean completed = markCompletedIfTerminal(order);
		if (!completed) {
			order.setStatus(StandingOrderStatus.ACTIVE);
		}
		put(order);
		if (completed) {
			notifyCompletion(order);
		}
	}

	@Override
	public Optional<StandingOrder> getClientStandingOrder(String clientId, String orderId) {
		return repository.findFirstByIdAndClientId(orderId, clientId);
	}

	@Override
	public Page<StandingOrder> getClientStandingOrdersPaged(String clientId, Pageable pageable) {
		return repository.findAllByClientId(clientId, pageable);
	}

	@Override
	public Page<StandingOrder> searchClientStandingOrders(String clientId, String search, Pageable pageable) {
		return repository.searchClientStandingOrders(clientId, escapeLikeWildcards(search), pageable);
	}

	@Override
	public StandingOrderExecutionSummary getExecutionSummary(String clientId, String orderId) {
		return transactionRepository.getStandingOrderExecutionSummary(clientId, orderId);
	}

	@Override
	public Page<Transaction> getExecutionHistory(String clientId, String orderId, Pageable pageable) {
		return transactionRepository.findAllByStandingOrderIdAndClientId(orderId, clientId, pageable);
	}

	@Override
	public List<StandingOrder> getDueOrders(LocalDate executionDate, int limit) {
		return repository.findAllByStatusInAndNextExecutionDateLessThanEqual(
				ACTIVE_STATUSES, executionDate, PageRequest.of(0, limit));
	}

	@Override
	@Transactional(Transactional.TxType.NOT_SUPPORTED)
	public void executeOrder(StandingOrder order) {

		// Lock is acquired and released OUTSIDE the inner tx so commit happens before
		// unlock(). Otherwise another node could tryLock() in the window between unlock
		// and commit, refetch under READ_COMMITTED, and fire a duplicate payment.
		FencedLock lock = hazelcastInstance.getCPSubsystem().getLock("standing-order-" + order.getId());
		if (!lock.tryLock()) {
			log.debug("Standing order {} is being processed by another instance, skipping", order.getId());
			return;
		}
		try {
			transactionTemplate.executeWithoutResult(status -> executeOrderLocked(order.getId()));
		} finally {
			lock.unlock();
		}
	}

	private void executeOrderLocked(String orderId) {

		StandingOrder order = repository.findById(orderId).orElse(null);
		if (order == null
				|| (order.getStatus() != StandingOrderStatus.ACTIVE
						&& order.getStatus() != StandingOrderStatus.RETRYING)) {
			return;
		}

		// An order set up before the account guard existed may carry a destination the rails will
		// reject ("9.14E+12" — the digits are gone). Setup is the gate for new orders, but the stored
		// order is the template for every occurrence, so a legacy one is judged here too. No retry can
		// succeed, so it is paused on the spot — before a row is written or any money moves — and the
		// initiator is told why; resuming it hits the same guard until the order is re-created.
		var accountDefect = AccountNumbers.defect(
				AccountNumbers.normalize(order.getBeneficiaryAccount()), AccountNumbers.Source.FORM);
		if (accountDefect.isPresent()) {
			log.error("Standing order {} paused: beneficiary account {}", order.getId(), accountDefect.get());
			order.setStatus(StandingOrderStatus.PAUSED);
			put(order);
			notifyInitiator(order, "Standing Order Auto-Paused",
					getStandingOrderAutoPausedEmailNotification(order, "Beneficiary account " + accountDefect.get()));
			return;
		}

		try {
			Transaction transaction = buildTransactionFromTemplate(order);

			if (order.isRequireAuthPerExecution()) {
				transaction = transactionRepository.save(transaction);
				QueuedAction queuedAction = QueuedAction.builder()
						.action(Action.TRANSACTION)
						.status(ActionStatus.PENDING)
						.resourceId(transaction.getId())
						.clientId(order.getClientId())
						.createdBy(order.getInitiatedBy())
						// Runs on the scheduler thread with no SecurityContext — flag it so initiateAction
						// skips the interactive initiator-permission gate (which would always FORBID here).
						.systemInitiated(true)
						.build();
				// Per-execution tier is determined by the actual execution amount + currency,
				// not the standing order's setup-time tier. A $15k monthly rent payment routes
				// through whatever tier applies to $15k each month it executes.
				var initResponse = authorizationService.initiateAction(
						queuedAction, transaction.getAmount(), transaction.getCurrency());
				// Initiation failures (e.g. tier routing — amount above the top tier's ceiling)
				// come back as a non-"00" response, not an exception. Throw so the catch below
				// fires the retry / auto-pause mechanism instead of silently advancing the
				// schedule with an unapprovable execution.
				if (!"00".equalsIgnoreCase(initResponse.getResponseCode())) {
					throw new ValidationException(StringUtils.hasText(initResponse.getResponseDescription())
							? initResponse.getResponseDescription()
							: "Standing order execution could not be queued for approval");
				}
			} else {
				// Commit the execution transaction BEFORE dispatching it. processApprovedTransaction runs
				// with the DB connection released (@Transactional NOT_SUPPORTED, so a slow core-banking call
				// can't pin the connection pool) and re-reads the row through put()/findById; a row still
				// uncommitted in this standing-order transaction would be invisible and the dispatch would
				// fail with NOT_FOUND. Persisting it in its own transaction first mirrors the interactive and
				// scheduled-job dispatch paths, which likewise hand an already-committed row to this method.
				final Transaction toDispatch = transaction;
				Transaction persisted = requireNewTransactionTemplate()
						.execute(status -> transactionRepository.save(toDispatch));
				Transaction processed = transactionService.processApprovedTransaction(persisted);
				// A dispatch left PROCESSING (a wallet leg awaiting its outcome, a ZIPIT the switch is still
				// settling) is NOT a failure: it has most likely paid. A retry would be a NEW transaction with
				// a fresh reference that nothing upstream de-duplicates — a second payment — so the schedule
				// advances as on success; the occurrence's own outcome is settled on its own row.
				if (processed != null && TranStatus.PROCESSING == processed.getStatus()) {
					log.warn("Standing order {} occurrence {} is still in flight ({}): advancing without retry",
							order.getId(), processed.getId(), processed.getResponseCode());
				// Treat upstream-rejected payments (non-"000" responseCode) as failures so
				// the retry / auto-pause mechanism actually fires. Without this check, a
				// failed-but-non-throwing transaction silently advances the schedule.
				} else if (processed != null
						&& processed.getResponseCode() != null
						&& !"000".equalsIgnoreCase(processed.getResponseCode())) {
					throw new ValidationException(StringUtils.hasText(processed.getResponseDescription())
							? processed.getResponseDescription()
							: "Standing order execution rejected by upstream");
				}
			}

			order.setCompletedOccurrences(order.getCompletedOccurrences() + 1);
			order.setLastExecutedAt(LocalDateTime.now());
			order.setConsecutiveFailures(0);
			order.setCurrentRetryCount(0);
			order.setNextMonthlyDate(computeNextMonthlyDate(order));
			order.setNextExecutionDate(order.getNextMonthlyDate());
			order.setStatus(StandingOrderStatus.ACTIVE);
			boolean completed = markCompletedIfTerminal(order);
			put(order);
			if (completed) {
				notifyCompletion(order);
			}

		} catch (Exception e) {
			log.error("Standing order execution failed (retry={}): {}",
					order.getCurrentRetryCount(), order.getId(), e);

			if (order.getCurrentRetryCount() < serviceConfig.getStandingOrderMaxRetries()) {
				order.setCurrentRetryCount(order.getCurrentRetryCount() + 1);
				order.setNextExecutionDate(nextBusinessDay(today()));
				order.setStatus(StandingOrderStatus.RETRYING);
				put(order);
				notifyInitiator(order, "Standing Order Retry Scheduled",
						getStandingOrderExecutionRetryEmailNotification(order, e.getMessage()));
			} else {
				order.setCurrentRetryCount(0);
				order.setConsecutiveFailures(order.getConsecutiveFailures() + 1);
				order.setNextMonthlyDate(computeNextMonthlyDate(order));
				order.setNextExecutionDate(order.getNextMonthlyDate());
				order.setStatus(StandingOrderStatus.ACTIVE);
				notifyInitiator(order, "Standing Order Failed",
						getStandingOrderExecutionFailureEmailNotification(order, e.getMessage()));

				// Exactly one terminal outcome beyond the failure notice already sent above.
				// Reaching the end wins over auto-pause: COMPLETED here is schedule-based (the happy
				// path marks it the same way), and pausing an order with no remaining occurrences is
				// meaningless — PAUSED implies "resumable". Only auto-pause an order that is still
				// running but failing repeatedly, so it stops retrying.
				if (markCompletedIfTerminal(order)) {
					put(order);
					notifyCompletion(order);
				} else if (order.getConsecutiveFailures() >= serviceConfig.getStandingOrderAutoPauseThreshold()) {
					order.setStatus(StandingOrderStatus.PAUSED);
					put(order);
					notifyInitiator(order, "Standing Order Auto-Paused",
							getStandingOrderAutoPausedEmailNotification(order, e.getMessage()));
				} else {
					put(order);
				}
			}
		}
	}

	// A REQUIRES_NEW template that commits its unit of work independently of the surrounding
	// standing-order transaction. Shares the injected template's transaction manager; built on first
	// use so it works whether the service is Spring-wired or constructed directly in a unit test.
	private TransactionTemplate requireNewTransactionTemplate() {
		TransactionTemplate template = requireNewTransactionTemplate;
		if (template == null) {
			template = new TransactionTemplate(transactionTemplate.getTransactionManager());
			template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
			requireNewTransactionTemplate = template;
		}
		return template;
	}

	// Lifecycle mutation (cancel/pause/resume) is restricted to the user who created the order.
	// Participant scoping already limits access to the client; this further restricts it to the
	// owner, so a colleague in the same client cannot pause/resume/cancel someone else's mandate.
	@SneakyThrows
	private void assertInitiator(StandingOrder order) {
		if (!order.getInitiatedBy().equals(WebUtil.getUserId())) {
			throw new ValidationException("Only the initiator can manage this standing order");
		}
	}

	private void notifyCompletion(StandingOrder order) {
		notifyInitiator(order, "Your Standing Order Is Complete",
				getStandingOrderCompletedEmailNotification(order));
	}

	@Override
	public JpaCrudRepository<StandingOrder> getRepository() {
		return repository;
	}

	@SneakyThrows
	private void validateSchedule(StandingOrder order) {

		if (order.getFrequency() != RecurringFrequency.MONTHLY) {
			throw new ValidationException("Only MONTHLY frequency is supported in this release");
		}

		LocalDate minStart = nextBusinessDay(today());
		if (order.getStartDate() == null || order.getStartDate().isBefore(minStart)) {
			throw new ValidationException("Start date must be at least the next business day");
		}

		DayOfWeek startDow = order.getStartDate().getDayOfWeek();
		if (startDow == DayOfWeek.SATURDAY || startDow == DayOfWeek.SUNDAY) {
			throw new ValidationException("Start date must fall on a business day (no weekends)");
		}

		if (order.getEndDate() == null && order.getTotalOccurrences() == null) {
			throw new ValidationException("Either an end date or total occurrences must be provided");
		}

		if (order.getEndDate() != null && order.getEndDate().isBefore(order.getStartDate())) {
			throw new ValidationException("End date must be on or after start date");
		}

		int maxMonths = systemSettingService.getStandingOrderMaxMonths();
		if (order.getEndDate() != null
				&& order.getEndDate().isAfter(order.getStartDate().plusMonths(maxMonths))) {
			throw new ValidationException(String.format("End date cannot exceed %d %s from start date",
					maxMonths, maxMonths == 1 ? "month" : "months"));
		}

		int maxOccurrences = systemSettingService.getStandingOrderMaxOccurrences();
		if (order.getTotalOccurrences() != null && order.getTotalOccurrences() > maxOccurrences) {
			throw new ValidationException(
					String.format("Maximum %d occurrences allowed", maxOccurrences));
		}

		if (order.getAmount() == null || order.getAmount().signum() <= 0) {
			throw new ValidationException("Amount must be greater than zero");
		}

		var account = clientAccountService.getClientAccount(WebUtil.getParticipantId(), order.getSourceAccountId())
				.orElseThrow(() -> new ValidationException("Failed to locate linked source account"));

		if (account.isReadOnlyAccount()) {
			throw new ValidationException("Source account is read-only and cannot be used for transactions");
		}

		// Server is canonical: do NOT trust client-sent sourceAccount/name/currency.
		// Derive all three from the validated linked account so the front-end never has
		// to send (or render) an unmasked account number.
		order.setSourceAccount(account.getAccountNumber());
		order.setSourceAccountName(account.getName());
		order.setCurrency(account.getCurrency());

		// Server-side whitelist mirroring the form's options. Without it a crafted request could
		// schedule a type the emitted transactions can't carry — e.g. TELEGRAPHIC, whose occurrences
		// would persist without the mandatory TT form data and fail at every execution.
		if (order.getExtendedType() != ExtendedType.INTERNAL
				&& order.getExtendedType() != ExtendedType.RTGS
				&& order.getExtendedType() != ExtendedType.ZIPIT) {
			throw new ValidationException("Standing orders support internal, RTGS and ZIPIT transfers only");
		}

		// RTGS and ZIPIT are external bank transfers — both require a beneficiary bank
		if (order.getExtendedType() == ExtendedType.RTGS || order.getExtendedType() == ExtendedType.ZIPIT) {
			var label = order.getExtendedType() == ExtendedType.ZIPIT ? "ZIPIT" : "RTGS";
			if (order.getBeneficiaryBankId() == null || order.getBeneficiaryBankId().isBlank()) {
				throw new ValidationException("Beneficiary bank is required for " + label + " standing orders");
			}
			// RTGS also needs the beneficiary name; ZIPIT does not — the destination bank resolves it.
			if (order.getExtendedType() == ExtendedType.RTGS
					&& (order.getBeneficiaryName() == null || order.getBeneficiaryName().isBlank())) {
				throw new ValidationException("Beneficiary name is required for RTGS standing orders");
			}
		}

		// ZIPIT: gated by the per-client-type feature matrix, and bank-account sources only (mirrors single
		// transfers).
		if (order.getExtendedType() == ExtendedType.ZIPIT) {
			if (!clientFeatureService.isEnabled(ClientFeature.ZIPIT, WebUtil.getParticipantId())) {
				throw new ValidationException("ZIPIT transfers are not available at the moment");
			}
			if ("WALLET".equalsIgnoreCase(account.getAccountType())) {
				throw new ValidationException("ZIPIT standing orders are available from bank accounts only");
			}
		}
	}

	private Transaction buildTransactionFromTemplate(StandingOrder order) {

		Transaction transaction = Transaction.builder()
				.type(TranType.TRANSFER)
				.status(TranStatus.INITIATED)
				.amount(order.getAmount())
				.currency(order.getCurrency())
				.extendedType(order.getExtendedType())
				.clientId(order.getClientId())
				.standingOrderId(order.getId())
				.sourceAccount(order.getSourceAccount())
				.sourceAccountName(order.getSourceAccountName())
				.sourceAccountId(order.getSourceAccountId())
				// Repaired, not raw: an order saved before the guard existed may still carry the spacing
				// or ".00" that setup now strips, and the rails reject those after the debit.
				.beneficiaryAccount(AccountNumbers.normalize(order.getBeneficiaryAccount()))
				.beneficiaryName(order.getBeneficiaryName())
				.beneficiaryBankName(order.getBeneficiaryBankName())
				.beneficiaryBankId(order.getBeneficiaryBankId())
				.beneficiaryBankSwiftCode(order.getBeneficiaryBankSwiftCode())
				.beneficiaryMsisdn(order.getBeneficiaryMsisdn())
				.beneficiaryId(order.getBeneficiaryId())
				.narration(order.getNarration())
				.beneficiaryDetailsOnStatement(order.isBeneficiaryDetailsOnStatement())
				.imttWaived(order.isImttWaived())
				.imttWaiverReason(order.getImttWaiverReason())
				.initiatedBy(order.getInitiatedBy())
				.initiatorName(order.getInitiatorName())
				.approvedBy(new ArrayList<>(order.getApprovedBy()))
				.build();

		// Mirror the canonical transfer flow (TransactionServiceImpl.initiate): resolve the
		// source account so we can flip INTERNAL → WALLET_TO_BANK / BANK_TO_WALLET and populate
		// sourceMsisdn when the source is a wallet. Without this, processApprovedTransaction
		// would dispatch every spawned payment as a plain bank-to-bank request, missing the
		// veengu leg required for wallet routing.
		clientAccountService.getClientAccount(order.getClientId(), order.getSourceAccountId())
				.ifPresent(account -> {
					if ("WALLET".equalsIgnoreCase(account.getAccountType())) {
						transaction.setSourceMsisdn(account.getMobileNumber());
					}
					mapTransferType(transaction, account.getAccountType());
				});

		return transaction;
	}

	private void notifyApprovers(StandingOrder order, String participantName, String actionId) {

		var approvers = userService.getClientUsersByPermission(
				order.getClientId(), SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);

		if (!CollectionUtils.isEmpty(approvers)) {
			var approverEmails = approvers.stream().map(User::getEmail).toArray(String[]::new);
			var content = getStandingOrderApprovalRequiredEmailNotification(order, participantName);
			var subject = String.format("Standing Order Approval Needed | %s [%s]",
					WebUtil.getParticipantName(),
					org.apache.commons.lang3.StringUtils.substring(actionId, 0, 4));
			notificationService.sendEmail(approverEmails, subject, content, true);
		}
	}

	private void notifyInitiator(StandingOrder order, String subjectPrefix, String content) {

		userService.get(order.getInitiatedBy()).ifPresent(initiator -> {
			var subject = String.format("%s | %s", subjectPrefix, WebUtil.getParticipantName());
			notificationService.sendEmail(new String[]{initiator.getEmail()}, subject, content, true);
		});
	}

	private LocalDate today() {
		return LocalDate.now(HARARE);
	}

	private LocalDate computeNextMonthlyDate(StandingOrder order) {
		return order.getNextMonthlyDate().plusMonths(1);
	}

	private boolean markCompletedIfTerminal(StandingOrder order) {
		if (isComplete(order)) {
			order.setStatus(StandingOrderStatus.COMPLETED);
			order.setNextExecutionDate(null);
			return true;
		}
		return false;
	}

	private boolean isComplete(StandingOrder order) {
		if (order.getEndDate() != null) {
			return order.getNextMonthlyDate().isAfter(order.getEndDate());
		}
		if (order.getTotalOccurrences() != null) {
			return order.getCompletedOccurrences() >= order.getTotalOccurrences();
		}
		return false;
	}

	private Integer computeExecutionDay(StandingOrder order) {
		// Cap at executionDayCap (default 28) to avoid Feb / short-month surprises.
		return Math.min(order.getStartDate().getDayOfMonth(), serviceConfig.getStandingOrderExecutionDayCap());
	}

	private LocalDate nextBusinessDay(LocalDate from) {
		LocalDate next = from.plusDays(1);
		while (next.getDayOfWeek() == DayOfWeek.SATURDAY || next.getDayOfWeek() == DayOfWeek.SUNDAY) {
			next = next.plusDays(1);
		}
		return next;
	}

}
