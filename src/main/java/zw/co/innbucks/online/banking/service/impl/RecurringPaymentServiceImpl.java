package zw.co.innbucks.online.banking.service.impl;

import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.cp.lock.FencedLock;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.RecurringPaymentExecutionSummary;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.RecurringFrequency;
import zw.co.innbucks.online.banking.domain.enums.RecurringPaymentStatus;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.RecurringPayment;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.repository.RecurringPaymentRepository;
import zw.co.innbucks.online.banking.repository.TransactionRepository;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.RecurringPaymentService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static zw.co.innbucks.online.banking.util.ServiceUtils.escapeLikeWildcards;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getRecurringPaymentActivatedEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getRecurringPaymentApprovalRequiredEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getRecurringPaymentAutoPausedEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getRecurringPaymentExecutionFailureEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getRecurringPaymentExecutionRetryEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getRecurringPaymentRejectedEmailNotification;

@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class RecurringPaymentServiceImpl extends AbstractJpaCrudService<RecurringPayment>
		implements RecurringPaymentService {

	private static final ZoneId  HARARE                = ZoneId.of("Africa/Harare");
	private static final int     MAX_RETRIES           = 2;
	private static final int     AUTO_PAUSE_THRESHOLD  = 3;
	private static final int     MAX_OCCURRENCES       = 12;
	private static final int     MAX_MONTHS            = 12;

	private static final List<RecurringPaymentStatus> ACTIVE_STATUSES = List.of(
			RecurringPaymentStatus.ACTIVE, RecurringPaymentStatus.RETRYING);

	final RecurringPaymentRepository repository;
	final TransactionRepository      transactionRepository;
	final UserService                userService;
	final ActionService              actionService;
	final ParticipantService         participantService;
	final ClientAccountService       clientAccountService;
	final NotificationService        notificationService;
	final AuthorizationService       authorizationService;
	final TransactionService         transactionService;
	final HazelcastInstance          hazelcastInstance;

	@Override
	@SneakyThrows
	public ActionResponseDto initiate(RecurringPayment payment) {

		if (!WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION))) {
			throw new ValidationException("You do not have permission to create recurring payments");
		}

		var participant = participantService.get(WebUtil.getParticipantId())
				.orElseThrow(() -> new ValidationException("Invalid participant"));

		validateSchedule(payment);

		payment.setNextExecutionDate(payment.getStartDate());
		payment.setNextMonthlyDate(payment.getStartDate());
		payment.setExecutionDay(computeExecutionDay(payment));
		payment = post(payment);

		var queuedAction = QueuedAction.builder()
				.action(Action.RECURRING_PAYMENT)
				.status(ActionStatus.PENDING)
				.createdBy(WebUtil.getUserId())
				.clientId(participant.getId())
				.resourceId(payment.getId())
				.build();

		var actionResponse = authorizationService.initiateAction(queuedAction);

		if (!"00".equalsIgnoreCase(actionResponse.getResponseCode())) {
			payment.setStatus(RecurringPaymentStatus.CANCELLED);
			put(payment);
			return actionResponse;
		}

		// Per-execution approval ON: schedule activates on client's own 2FA only;
		// per-execution approvers will be invoked at each monthly run.
		// Per-execution approval OFF: route through the participant's actual AuthType.
		AuthType effectiveAuthType = payment.isRequireAuthPerExecution()
				? AuthType.SIMPLE
				: participant.getAuthType();

		if (effectiveAuthType == AuthType.SIMPLE) {
			return authorizationService.initiateActionApproval(queuedAction);
		}

		notifyApprovers(payment, participant.getName(), queuedAction.getId());

		return ActionResponseDto.builder()
				.resourceId(payment.getId())
				.responseCode("003")
				.twoFactorAuthEnabled(actionResponse.isTwoFactorAuthEnabled())
				.responseDescription("Recurring payment initiated and pending authorization from another user.")
				.build();
	}

	@Override
	@SneakyThrows
	public RecurringPayment processApproval(ActionApprovalRequest request) {

		if (!WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION))) {
			throw new ValidationException("You do not have permission to approve recurring payments");
		}

		QueuedAction queuedAction;
		if (request.getStatus() == ApprovalStatus.REJECTED) {
			queuedAction = actionService.getActionByResource(request.getResourceId(), WebUtil.getParticipantId())
					.orElseThrow(() -> new ValidationException("Approval action not found"));
		} else {
			queuedAction = actionService.getAndValidateAction(request.getActionId(), WebUtil.getParticipantId());
		}

		String paymentId = request.getStatus() == ApprovalStatus.REJECTED
				? request.getResourceId() : queuedAction.getResourceId();

		RecurringPayment payment = repository.findFirstByIdAndClientId(paymentId, WebUtil.getParticipantId())
				.orElseThrow(() -> new ValidationException("Recurring payment not found"));

		if (payment.getStatus() != RecurringPaymentStatus.INITIATED
				&& payment.getStatus() != RecurringPaymentStatus.PARTIALLY_APPROVED) {
			throw new ValidationException("Recurring payment is no longer eligible for approval");
		}

		var authResponse = authorizationService.authorizeAction(request, queuedAction);

		if ("00".equals(authResponse.getResponseCode())) {
			List<String> approvedBy = new ArrayList<>(Collections.singletonList(WebUtil.getUserFullName()));
			approvedBy.addAll(payment.getApprovedBy());
			payment.setApprovedBy(approvedBy);
			payment.setStatus(RecurringPaymentStatus.ACTIVE);
			put(payment);
			notifyInitiator(payment, "Your Recurring Payment Is Active",
					getRecurringPaymentActivatedEmailNotification(payment));
		} else if ("01".equals(authResponse.getResponseCode())) {
			List<String> approvedBy = new ArrayList<>(Collections.singletonList(WebUtil.getUserFullName()));
			approvedBy.addAll(payment.getApprovedBy());
			payment.setApprovedBy(approvedBy);
			payment.setStatus(RecurringPaymentStatus.PARTIALLY_APPROVED);
			put(payment);
		} else if ("02".equals(authResponse.getResponseCode())) {
			List<String> rejectedBy = new ArrayList<>(Collections.singletonList(WebUtil.getUserFullName()));
			rejectedBy.addAll(payment.getRejectedBy());
			payment.setRejectedBy(rejectedBy);
			payment.setRejectedReason(request.getMessage());
			payment.setStatus(RecurringPaymentStatus.CANCELLED);
			put(payment);
			notifyInitiator(payment, "Your Recurring Payment Has Been Rejected",
					getRecurringPaymentRejectedEmailNotification(payment));
		} else {
			throw new ValidationException(authResponse.getResponseDescription());
		}

		return payment;
	}

	@Override
	@SneakyThrows
	public void cancel(String paymentId) {

		RecurringPayment payment = repository.findFirstByIdAndClientId(paymentId, WebUtil.getParticipantId())
				.orElseThrow(() -> new ValidationException("Recurring payment not found"));

		var allowed = List.of(RecurringPaymentStatus.INITIATED,
				RecurringPaymentStatus.ACTIVE,
				RecurringPaymentStatus.PAUSED,
				RecurringPaymentStatus.RETRYING);
		if (!allowed.contains(payment.getStatus())) {
			throw new ValidationException("Recurring payment is no longer eligible for cancellation");
		}

		if (!payment.getInitiatedBy().equals(WebUtil.getUserId())) {
			throw new ValidationException("Only the initiator can cancel this recurring payment");
		}

		payment.setStatus(RecurringPaymentStatus.CANCELLED);
		payment.setCancelledBy(WebUtil.getUserFullName());
		payment.setNextExecutionDate(null);
		put(payment);

		actionService.getActionByResource(paymentId, WebUtil.getParticipantId())
				.ifPresent(action -> {
					action.setStatus(ActionStatus.CANCELLED);
					actionService.put(action);
				});
	}

	@Override
	@SneakyThrows
	public void pause(String paymentId) {

		RecurringPayment payment = repository.findFirstByIdAndClientId(paymentId, WebUtil.getParticipantId())
				.orElseThrow(() -> new ValidationException("Recurring payment not found"));

		if (payment.getStatus() != RecurringPaymentStatus.ACTIVE
				&& payment.getStatus() != RecurringPaymentStatus.RETRYING) {
			throw new ValidationException("Only active or retrying schedules can be paused");
		}

		payment.setStatus(RecurringPaymentStatus.PAUSED);
		put(payment);
	}

	@Override
	@SneakyThrows
	public void resume(String paymentId) {

		RecurringPayment payment = repository.findFirstByIdAndClientId(paymentId, WebUtil.getParticipantId())
				.orElseThrow(() -> new ValidationException("Recurring payment not found"));

		if (payment.getStatus() != RecurringPaymentStatus.PAUSED) {
			throw new ValidationException("Only paused schedules can be resumed");
		}

		// If the canonical monthly date elapsed during the pause, advance it forward
		// so we don't fire stale occurrences in a single tick.
		LocalDate today = today();
		if (payment.getNextMonthlyDate() != null && payment.getNextMonthlyDate().isBefore(today)) {
			while (payment.getNextMonthlyDate().isBefore(today)) {
				payment.setNextMonthlyDate(payment.getNextMonthlyDate().plusMonths(1));
			}
			payment.setNextExecutionDate(payment.getNextMonthlyDate());
		}

		payment.setConsecutiveFailures(0);
		if (!markCompletedIfTerminal(payment)) {
			payment.setStatus(RecurringPaymentStatus.ACTIVE);
		}
		put(payment);
	}

	@Override
	public List<RecurringPayment> getClientRecurringPayments(String clientId) {
		return repository.findAllByClientIdOrderByCreatedDesc(clientId);
	}

	@Override
	public Optional<RecurringPayment> getClientRecurringPayment(String clientId, String paymentId) {
		return repository.findFirstByIdAndClientId(paymentId, clientId);
	}

	@Override
	public Page<RecurringPayment> getClientRecurringPaymentsPaged(String clientId, Pageable pageable) {
		return repository.findAllByClientId(clientId, pageable);
	}

	@Override
	public Page<RecurringPayment> searchClientRecurringPayments(String clientId, String search, Pageable pageable) {
		return repository.searchClientRecurringPayments(clientId, escapeLikeWildcards(search), pageable);
	}

	@Override
	public RecurringPaymentExecutionSummary getExecutionSummary(String clientId, String paymentId) {
		return transactionRepository.getRecurringPaymentExecutionSummary(clientId, paymentId);
	}

	@Override
	public Page<Transaction> getExecutionHistory(String clientId, String paymentId, Pageable pageable) {
		return transactionRepository.findAllByRecurringPaymentIdAndClientId(paymentId, clientId, pageable);
	}

	@Override
	public long countActiveSchedulesByBeneficiary(String clientId, String beneficiaryAccount) {
		return repository.countActiveSchedulesByBeneficiary(clientId, beneficiaryAccount);
	}

	@Override
	public List<RecurringPayment> getDuePayments(LocalDate executionDate) {
		return repository.findAllByStatusInAndNextExecutionDateLessThanEqual(ACTIVE_STATUSES, executionDate);
	}

	@Override
	public void executePayment(RecurringPayment payment) {

		FencedLock lock = hazelcastInstance.getCPSubsystem().getLock("recurring-payment-" + payment.getId());
		if (!lock.tryLock()) {
			log.debug("Schedule {} is being processed by another instance, skipping", payment.getId());
			return;
		}
		try {
			executePaymentLocked(payment.getId());
		} finally {
			lock.unlock();
		}
	}

	private void executePaymentLocked(String paymentId) {

		RecurringPayment payment = repository.findById(paymentId).orElse(null);
		if (payment == null
				|| (payment.getStatus() != RecurringPaymentStatus.ACTIVE
						&& payment.getStatus() != RecurringPaymentStatus.RETRYING)) {
			return;
		}

		try {
			Transaction transaction = buildTransactionFromTemplate(payment);
			transaction = transactionRepository.save(transaction);

			if (payment.isRequireAuthPerExecution()) {
				QueuedAction queuedAction = QueuedAction.builder()
						.action(Action.TRANSACTION)
						.status(ActionStatus.PENDING)
						.resourceId(transaction.getId())
						.clientId(payment.getClientId())
						.createdBy(payment.getInitiatedBy())
						.build();
				authorizationService.initiateAction(queuedAction);
			} else {
				transactionService.processApprovedTransaction(transaction);
			}

			payment.setCompletedOccurrences(payment.getCompletedOccurrences() + 1);
			payment.setLastExecutedAt(LocalDateTime.now());
			payment.setConsecutiveFailures(0);
			payment.setCurrentRetryCount(0);
			payment.setNextMonthlyDate(computeNextMonthlyDate(payment));
			payment.setNextExecutionDate(payment.getNextMonthlyDate());
			payment.setStatus(RecurringPaymentStatus.ACTIVE);
			markCompletedIfTerminal(payment);
			put(payment);

		} catch (Exception e) {
			log.error("Recurring payment execution failed (retry={}): {}",
					payment.getCurrentRetryCount(), payment.getId(), e);

			if (payment.getCurrentRetryCount() < MAX_RETRIES) {
				payment.setCurrentRetryCount(payment.getCurrentRetryCount() + 1);
				payment.setNextExecutionDate(nextBusinessDay(today()));
				payment.setStatus(RecurringPaymentStatus.RETRYING);
				put(payment);
				notifyInitiator(payment, "Recurring Payment Retry Scheduled",
						getRecurringPaymentExecutionRetryEmailNotification(payment, e.getMessage()));
			} else {
				payment.setCurrentRetryCount(0);
				payment.setConsecutiveFailures(payment.getConsecutiveFailures() + 1);
				payment.setNextMonthlyDate(computeNextMonthlyDate(payment));
				payment.setNextExecutionDate(payment.getNextMonthlyDate());
				payment.setStatus(RecurringPaymentStatus.ACTIVE);
				notifyInitiator(payment, "Recurring Payment Failed",
						getRecurringPaymentExecutionFailureEmailNotification(payment, e.getMessage()));

				if (payment.getConsecutiveFailures() >= AUTO_PAUSE_THRESHOLD) {
					payment.setStatus(RecurringPaymentStatus.PAUSED);
					notifyInitiator(payment, "Recurring Payment Auto-Paused",
							getRecurringPaymentAutoPausedEmailNotification(payment));
				}
				markCompletedIfTerminal(payment);
				put(payment);
			}
		}
	}

	@Override
	public JpaCrudRepository<RecurringPayment> getRepository() {
		return repository;
	}

	@SneakyThrows
	private void validateSchedule(RecurringPayment payment) {

		if (payment.getFrequency() != RecurringFrequency.MONTHLY) {
			throw new ValidationException("Only MONTHLY frequency is supported in this release");
		}

		LocalDate minStart = nextBusinessDay(today());
		if (payment.getStartDate() == null || payment.getStartDate().isBefore(minStart)) {
			throw new ValidationException("Start date must be at least the next business day");
		}

		if (payment.getEndDate() == null && payment.getTotalOccurrences() == null) {
			throw new ValidationException("Either an end date or total occurrences must be provided");
		}

		if (payment.getEndDate() != null
				&& payment.getEndDate().isAfter(payment.getStartDate().plusMonths(MAX_MONTHS))) {
			throw new ValidationException(
					String.format("End date cannot exceed %d months from start date", MAX_MONTHS));
		}

		if (payment.getTotalOccurrences() != null && payment.getTotalOccurrences() > MAX_OCCURRENCES) {
			throw new ValidationException(
					String.format("Maximum %d occurrences allowed", MAX_OCCURRENCES));
		}

		if (payment.getAmount() == null || payment.getAmount().signum() <= 0) {
			throw new ValidationException("Amount must be greater than zero");
		}

		var account = clientAccountService.getClientAccount(WebUtil.getParticipantId(), payment.getSourceAccountId())
				.orElseThrow(() -> new ValidationException("Failed to locate linked source account"));

		if (account.isReadOnlyAccount()) {
			throw new ValidationException("Source account is read-only and cannot be used for transactions");
		}

		payment.setSourceAccount(account.getAccountNumber());

		if (payment.getExtendedType() == ExtendedType.RTGS) {
			if (payment.getBeneficiaryBankId() == null || payment.getBeneficiaryBankId().isBlank()) {
				throw new ValidationException("Beneficiary bank is required for RTGS recurring payments");
			}
			if (payment.getBeneficiaryName() == null || payment.getBeneficiaryName().isBlank()) {
				throw new ValidationException("Beneficiary name is required for RTGS recurring payments");
			}
		}
	}

	private Transaction buildTransactionFromTemplate(RecurringPayment payment) {

		Transaction transaction = Transaction.builder()
				.type(TranType.TRANSFER)
				.status(TranStatus.INITIATED)
				.amount(payment.getAmount())
				.currency(payment.getCurrency())
				.extendedType(payment.getExtendedType())
				.clientId(payment.getClientId())
				.recurringPaymentId(payment.getId())
				.sourceAccount(payment.getSourceAccount())
				.sourceAccountName(payment.getSourceAccountName())
				.sourceAccountId(payment.getSourceAccountId())
				.beneficiaryAccount(payment.getBeneficiaryAccount())
				.beneficiaryName(payment.getBeneficiaryName())
				.beneficiaryBankName(payment.getBeneficiaryBankName())
				.beneficiaryBankId(payment.getBeneficiaryBankId())
				.beneficiaryBankSwiftCode(payment.getBeneficiaryBankSwiftCode())
				.beneficiaryMsisdn(payment.getBeneficiaryMsisdn())
				.beneficiaryId(payment.getBeneficiaryId())
				.narration(payment.getNarration())
				.beneficiaryDetailsOnStatement(payment.isBeneficiaryDetailsOnStatement())
				.imttWaived(payment.isImttWaived())
				.imttWaiverReason(payment.getImttWaiverReason())
				.initiatedBy(payment.getInitiatedBy())
				.initiatorName(payment.getInitiatorName())
				.approvedBy(new ArrayList<>(payment.getApprovedBy()))
				.build();

		return transaction;
	}

	private void notifyApprovers(RecurringPayment payment, String participantName, String actionId) {

		var approvers = userService.getClientUsersByPermission(
				payment.getClientId(), SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);

		if (!CollectionUtils.isEmpty(approvers)) {
			var approverEmails = approvers.stream().map(User::getEmail).toArray(String[]::new);
			var content = getRecurringPaymentApprovalRequiredEmailNotification(payment, participantName);
			var subject = String.format("Recurring Payment Approval Needed | %s [%s]",
					WebUtil.getParticipantName(),
					org.apache.commons.lang3.StringUtils.substring(actionId, 0, 4));
			notificationService.sendEmail(approverEmails, subject, content, true);
		}
	}

	private void notifyInitiator(RecurringPayment payment, String subjectPrefix, String content) {

		userService.get(payment.getInitiatedBy()).ifPresent(initiator -> {
			var subject = String.format("%s | %s", subjectPrefix, WebUtil.getParticipantName());
			notificationService.sendEmail(new String[]{initiator.getEmail()}, subject, content, true);
		});
	}

	private LocalDate today() {
		return LocalDate.now(HARARE);
	}

	private LocalDate computeNextMonthlyDate(RecurringPayment payment) {
		return payment.getNextMonthlyDate().plusMonths(1);
	}

	private boolean markCompletedIfTerminal(RecurringPayment payment) {
		if (isComplete(payment)) {
			payment.setStatus(RecurringPaymentStatus.COMPLETED);
			payment.setNextExecutionDate(null);
			return true;
		}
		return false;
	}

	private boolean isComplete(RecurringPayment payment) {
		if (payment.getEndDate() != null) {
			return payment.getNextMonthlyDate().isAfter(payment.getEndDate());
		}
		if (payment.getTotalOccurrences() != null) {
			return payment.getCompletedOccurrences() >= payment.getTotalOccurrences();
		}
		return false;
	}

	private Integer computeExecutionDay(RecurringPayment payment) {
		// Cap at 28 to avoid Feb / short-month surprises.
		return Math.min(payment.getStartDate().getDayOfMonth(), 28);
	}

	private LocalDate nextBusinessDay(LocalDate from) {
		LocalDate next = from.plusDays(1);
		while (next.getDayOfWeek() == DayOfWeek.SATURDAY || next.getDayOfWeek() == DayOfWeek.SUNDAY) {
			next = next.plusDays(1);
		}
		return next;
	}

}
