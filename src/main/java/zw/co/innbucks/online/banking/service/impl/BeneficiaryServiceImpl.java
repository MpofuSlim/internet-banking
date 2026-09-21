package zw.co.innbucks.online.banking.service.impl;

import jakarta.transaction.Transactional;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.BeneficiaryStatus;
import zw.co.innbucks.online.banking.domain.enums.BeneficiaryType;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.Beneficiary;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.repository.BeneficiaryRepository;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AuthProfileService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.BeneficiaryService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.util.AccountNumbers;
import zw.co.innbucks.online.banking.util.ResponseCodes;
import zw.co.innbucks.online.banking.util.WebUtil;

import zw.co.innbucks.core.dto.enums.Currency;

import java.time.LocalDateTime;

import static zw.co.innbucks.online.banking.util.ServiceUtils.escapeLikeWildcards;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getBeneficiaryApprovalRequiredEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getBeneficiaryRejectedEmailNotification;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Slf4j
@Service
@Transactional
public class BeneficiaryServiceImpl extends AbstractJpaCrudService<Beneficiary> implements BeneficiaryService {

	private static final List<BeneficiaryStatus> NON_TERMINAL_STATUSES = List.of(
			BeneficiaryStatus.ACTIVE, BeneficiaryStatus.INITIATED, BeneficiaryStatus.PARTIALLY_APPROVED);

	final BeneficiaryRepository    repository;
	final UserService              userService;
	final ActionService            actionService;
	final SystemSettingService     systemSettingService;
	final ParticipantService       participantService;
	final AuthProfileService       authProfileService;
	final NotificationService      notificationService;
	final AuthorizationService     authorizationService;
	final TransactionService       transactionService;
	final ApprovalDelegator        approvalDelegator;
	final ClientFeatureService     clientFeatureService;
	final AuditEventPublisher      auditEventPublisher;

	private static final String AUDIT_RESOURCE_TYPE = "Beneficiary";

	public BeneficiaryServiceImpl(BeneficiaryRepository repository, UserService userService,
	                              ActionService actionService, SystemSettingService systemSettingService,
	                              ParticipantService participantService, AuthProfileService authProfileService,
	                              NotificationService notificationService, AuthorizationService authorizationService,
	                              @Lazy TransactionService transactionService, ApprovalDelegator approvalDelegator,
                              ClientFeatureService clientFeatureService, AuditEventPublisher auditEventPublisher) {

		this.repository = repository;
		this.userService = userService;
		this.actionService = actionService;
		this.systemSettingService = systemSettingService;
		this.participantService = participantService;
		this.authProfileService = authProfileService;
		this.notificationService = notificationService;
		this.authorizationService = authorizationService;
		this.transactionService = transactionService;
		this.approvalDelegator = approvalDelegator;
		this.clientFeatureService = clientFeatureService;
		this.auditEventPublisher = auditEventPublisher;
	}

	@Override
	@SneakyThrows
	public ActionResponseDto create(Beneficiary beneficiary) {

		// Standalone Beneficiaries page. Killed for this client → refuse outright (the nav is hidden too,
		// but the endpoint is reachable by hand). The mid-transfer save path is handled separately below.
		if (!clientFeatureService.isEnabledForCurrentClient(ClientFeature.BENEFICIARIES)) {
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Beneficiaries are not available on this profile")
					.build();
		}

		var participant = validateAndGetParticipant(beneficiary);

		validateBeneficiaryFields(beneficiary);
		enrichBankDetails(beneficiary);
		beneficiary = post(beneficiary);

		// Initiate approval workflow
		var queuedAction = QueuedAction.builder()
				.action(Action.ADD_BENEFICIARY)
				.status(ActionStatus.PENDING)
				.createdBy(WebUtil.getUserId())
				.clientId(participant.getId())
				.resourceId(beneficiary.getId())
				.build();

		var actionResponse = authorizationService.initiateAction(queuedAction);

		if ("00".equalsIgnoreCase(actionResponse.getResponseCode())) {

			recordBeneficiaryCreated(beneficiary, "Beneficiaries page");

			if (AuthType.SIMPLE == participant.getAuthType()) {
				// SIMPLE auth: immediately trigger 2FA approval
				return authorizationService.initiateActionApproval(queuedAction);
			} else {
				// BASIC/EXTENDED: notify approvers and wait
				beneficiary.setResponseCode(ResponseCodes.TRAN_PENDING_AUTHORIZATION);
				beneficiary.setResponseDescription("Request initiated and is now pending authorization");
				put(beneficiary);

				notifyApprovers(beneficiary, participant.getName(), queuedAction.getId());

				return ActionResponseDto.builder()
						.resourceId(beneficiary.getId())
						.responseCode(beneficiary.getResponseCode())
						.twoFactorAuthEnabled(actionResponse.isTwoFactorAuthEnabled())
						.responseDescription("Your beneficiary has been successfully initiated and is now pending " +
								"authorization from another user.")
						.build();
			}
		} else {
			beneficiary.setStatus(BeneficiaryStatus.REJECTED);
			beneficiary.setResponseCode(actionResponse.getResponseCode());
			beneficiary.setResponseDescription(actionResponse.getResponseDescription());
			put(beneficiary);
			return actionResponse;
		}
	}

	@Override
	@SneakyThrows
	public ActionResponseDto createFromTransaction(Beneficiary beneficiary) {

		// Mid-transfer "save beneficiary" tick. If beneficiaries are killed for this client, SKIP the save
		// silently — never abort the transfer over a declined convenience save (the caller ignores this
		// result and only logs failures, so returning a non-success code here is safe and does nothing).
		if (!clientFeatureService.isEnabledForCurrentClient(ClientFeature.BENEFICIARIES)) {
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Beneficiary not saved — feature unavailable")
					.build();
		}

		var violation = validateForTransactionSave(beneficiary);
		if (violation.isPresent()) return violation.get();

		var participant = participantService.get(WebUtil.getParticipantId())
				.orElseThrow(() -> new ValidationException("Invalid participant"));

		enrichBankDetails(beneficiary);
		beneficiary = post(beneficiary);

		// Initiate approval workflow
		var queuedAction = QueuedAction.builder()
				.action(Action.ADD_BENEFICIARY)
				.status(ActionStatus.PENDING)
				.createdBy(WebUtil.getUserId())
				.clientId(participant.getId())
				.resourceId(beneficiary.getId())
				.build();

		var actionResponse = authorizationService.initiateAction(queuedAction);

		if ("00".equalsIgnoreCase(actionResponse.getResponseCode())) {
			recordBeneficiaryCreated(beneficiary, "Transfer form");

			// NEVER trigger immediate 2FA - always wait for separate approval
			beneficiary.setResponseCode(ResponseCodes.TRAN_PENDING_AUTHORIZATION);
			beneficiary.setResponseDescription("Beneficiary saved from transfer and pending authorization");
			put(beneficiary);

			notifyApprovers(beneficiary, participant.getName(), queuedAction.getId());

			return ActionResponseDto.builder()
					.resourceId(beneficiary.getId())
					.responseCode(ResponseCodes.TRAN_PENDING_AUTHORIZATION)
					.responseDescription("Beneficiary saved and pending approval")
					.build();
		} else {
			beneficiary.setStatus(BeneficiaryStatus.REJECTED);
			beneficiary.setResponseCode(actionResponse.getResponseCode());
			beneficiary.setResponseDescription(actionResponse.getResponseDescription());
			put(beneficiary);
			return actionResponse;
		}
	}

	@Override
	@SneakyThrows
	public Beneficiary processApproval(ActionApprovalRequest request) {

		if (!WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION))) {
			throw new ValidationException("You do not have permission to approve beneficiaries");
		}

		return approvalDelegator.process(request, new ApprovalFlowHooks());
	}

	/** Variance points for {@link ApprovalDelegator} — the flow order lives there. */
	private final class ApprovalFlowHooks implements ApprovalDelegator.Hooks<Beneficiary, Beneficiary> {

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
		public Optional<Beneficiary> loadResource(QueuedAction action, ActionApprovalRequest request) {
			return repository.findFirstByIdAndClientId(action.getResourceId(), WebUtil.getParticipantId());
		}

		@Override
		public boolean isEligible(Beneficiary beneficiary) {
			return beneficiary.getStatus() == BeneficiaryStatus.INITIATED
					|| beneficiary.getStatus() == BeneficiaryStatus.PARTIALLY_APPROVED;
		}

		@Override
		@SneakyThrows
		public Beneficiary actionNotFound(ActionApprovalRequest request) {
			throw new ValidationException("Approval action not found");
		}

		@Override
		@SneakyThrows
		public Beneficiary resourceNotFound(QueuedAction action) {
			throw new ValidationException("Beneficiary not found");
		}

		@Override
		@SneakyThrows
		public Beneficiary notEligible(Beneficiary beneficiary) {
			throw new ValidationException("Beneficiary is no longer eligible for approval");
		}

		@Override
		public Beneficiary approved(Beneficiary beneficiary, ActionApprovalRequest request,
		                            ActionResponseDto authResponse) {
			beneficiary.setApprovedBy(WebUtil.prependCurrentUser(beneficiary.getApprovedBy()));
			beneficiary.setStatus(BeneficiaryStatus.ACTIVE);
			beneficiary.setResponseCode(authResponse.getResponseCode());
			beneficiary.setResponseDescription(authResponse.getResponseDescription());
			put(beneficiary);
			return beneficiary;
		}

		@Override
		public Beneficiary partiallyApproved(Beneficiary beneficiary, ActionResponseDto authResponse) {
			beneficiary.setApprovedBy(WebUtil.prependCurrentUser(beneficiary.getApprovedBy()));
			beneficiary.setStatus(BeneficiaryStatus.PARTIALLY_APPROVED);
			beneficiary.setResponseCode(authResponse.getResponseCode());
			beneficiary.setResponseDescription(authResponse.getResponseDescription());
			put(beneficiary);
			return beneficiary;
		}

		@Override
		public Beneficiary rejected(Beneficiary beneficiary, ActionApprovalRequest request,
		                            ActionResponseDto authResponse) {
			beneficiary.setRejectedBy(WebUtil.prependCurrentUser(beneficiary.getRejectedBy()));
			beneficiary.setRejectedReason(request.getMessage());
			beneficiary.setStatus(BeneficiaryStatus.REJECTED);
			beneficiary.setResponseCode(authResponse.getResponseCode());
			beneficiary.setResponseDescription(authResponse.getResponseDescription());
			put(beneficiary);

			var initiatorOptional = userService.get(beneficiary.getInitiatedBy());
			if (initiatorOptional.isPresent()) {
				var notificationContent = getBeneficiaryRejectedEmailNotification(beneficiary);
				var subject = String.format("Your Beneficiary Has Been Rejected | %s",
						WebUtil.getParticipantName());
				notificationService.sendEmail(
						new String[]{initiatorOptional.get().getEmail()},
						subject, notificationContent, true);
			}
			return beneficiary;
		}

		@Override
		@SneakyThrows
		public Beneficiary unhandled(ActionResponseDto authResponse) {
			// Error response (e.g. already approved, unauthorized) — do not persist to entity
			throw new ValidationException(authResponse.getResponseDescription());
		}
	}

	@Override
	@SneakyThrows
	public void cancel(String beneficiaryId) {

		Beneficiary beneficiary = repository.findFirstByIdAndClientId(
						beneficiaryId, WebUtil.getParticipantId())
				.orElseThrow(() -> new ValidationException("Beneficiary not found"));

		if (beneficiary.getStatus() != BeneficiaryStatus.INITIATED &&
				beneficiary.getStatus() != BeneficiaryStatus.PARTIALLY_APPROVED) {
			throw new ValidationException("The beneficiary is no longer eligible for cancellation");
		}

		if (!beneficiary.getInitiatedBy().equals(WebUtil.getUserId())) {
			throw new ValidationException("Only the initiator can cancel this beneficiary");
		}

		beneficiary.setStatus(BeneficiaryStatus.CANCELLED);
		beneficiary.setResponseCode(ResponseCodes.REJECTED);
		beneficiary.setResponseDescription("Request cancelled by initiator");
		put(beneficiary);

		//invalidate queued action to prevent stale approvals
		actionService.getActionByResource(beneficiaryId, WebUtil.getParticipantId())
				.ifPresent(action -> {
					action.setStatus(ActionStatus.CANCELLED);
					actionService.put(action);
				});

		recordBeneficiaryRemoved(beneficiary, "Cancelled by initiator before approval");
	}

	@Override
	@SneakyThrows
	public void archive(String beneficiaryId) {

		Beneficiary beneficiary = repository.findFirstByIdAndClientId(
						beneficiaryId, WebUtil.getParticipantId())
				.orElseThrow(() -> new ValidationException("Beneficiary not found"));

		var allowedStatuses = List.of(BeneficiaryStatus.ACTIVE, BeneficiaryStatus.REJECTED, BeneficiaryStatus.CANCELLED);
		if (!allowedStatuses.contains(beneficiary.getStatus())) {
			throw new ValidationException("Beneficiary cannot be deleted in its current state");
		}

		if (beneficiary.getStatus() == BeneficiaryStatus.ACTIVE) {
			long pendingCount = transactionService.countPendingByBeneficiary(
					beneficiary.getClientId(), beneficiaryId);

			if (pendingCount > 0) {
				throw new ValidationException(
						String.format("Cannot delete beneficiary with %d pending transaction(s)", pendingCount));
			}
		}

		beneficiary.setDeleted(LocalDateTime.now());
		put(beneficiary);

		recordBeneficiaryRemoved(beneficiary, "Deleted from the beneficiaries list");
	}

	/**
	 * A beneficiary is who the client's money can be sent to, so both ends of its life are recorded.
	 * The account number is masked by the sanitizer on the way in — enough to recognise, not to reuse.
	 */
	private void recordBeneficiaryCreated(Beneficiary beneficiary, String source) {

		var event = AuditEvent.builder()
				.action(AuditAction.BENEFICIARY_CREATED)
				.result(AuditResult.SUCCESS)
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(beneficiary.getId())
				.build();
		event.with("beneficiaryName", beneficiary.getName());
		event.with("beneficiaryAccount", beneficiary.getAccountNumber());
		event.with("type", beneficiary.getType());
		event.with("bankName", beneficiary.getBankName());
		event.with("source", source);
		auditEventPublisher.publish(event);
	}

	private void recordBeneficiaryRemoved(Beneficiary beneficiary, String reason) {

		var event = AuditEvent.builder()
				.action(AuditAction.BENEFICIARY_DELETED)
				.result(AuditResult.SUCCESS)
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(beneficiary.getId())
				.build();
		event.with("beneficiaryName", beneficiary.getName());
		event.with("beneficiaryAccount", beneficiary.getAccountNumber());
		event.with("reason", reason);
		auditEventPublisher.publish(event);
	}

	@Override
	public void updateUsage(String beneficiaryId) {

		// Atomic DB-side increment — a read-modify-write here loses concurrent bumps (no @Version on
		// Beneficiary). Client-scoped so a guessed id can't touch another tenant's counter.
		repository.incrementUsage(beneficiaryId, WebUtil.getParticipantId(), LocalDateTime.now());
	}

	@Override
	public List<Beneficiary> getClientBeneficiaries(String clientId) {
		return repository.findAllByClientIdOrderByCreatedDesc(clientId);
	}

	@Override
	public List<Beneficiary> getActiveBeneficiaries(String clientId) {
		return repository.findAllByClientIdAndStatusOrderByNameAsc(clientId, BeneficiaryStatus.ACTIVE);
	}

	@Override
	public List<Beneficiary> getActiveBeneficiariesByType(String clientId, BeneficiaryType type) {
		return repository.findAllByClientIdAndStatusAndTypeOrderByNameAsc(
				clientId, BeneficiaryStatus.ACTIVE, type);
	}

	@Override
	public Optional<Beneficiary> getClientBeneficiary(String clientId, String beneficiaryId) {
		return repository.findFirstByIdAndClientId(beneficiaryId, clientId);
	}

	@Override
	public Page<Beneficiary> getClientBeneficiariesPaged(String clientId, Pageable pageable) {
		return repository.findAllByClientId(clientId, pageable);
	}

	@Override
	public Page<Beneficiary> searchClientBeneficiaries(String clientId, String search, Pageable pageable) {
		return repository.searchClientBeneficiaries(clientId, escapeLikeWildcards(search), pageable);
	}

	/**
	 * Shared validation for direct beneficiary creation (throws on violation).
	 * Checks permission, account shape, participant, limit, and duplicate.
	 */
	@SneakyThrows
	private Participant validateAndGetParticipant(Beneficiary beneficiary) {

		if (!WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION))) {
			throw new ValidationException("You do not have permission to create beneficiaries");
		}

		// Same rule as a transfer: repair what a spreadsheet did, then refuse what it cannot repair BEFORE
		// the duplicate check compares it and before it is saved for every future transfer to reuse.
		// The mid-transfer save path needs no check: its account already passed initiate().
		beneficiary.setAccountNumber(AccountNumbers.normalize(beneficiary.getAccountNumber()));
		var accountDefect = AccountNumbers.defect(beneficiary.getAccountNumber(), AccountNumbers.Source.FORM);
		if (accountDefect.isPresent()) {
			throw new ValidationException("Account number " + accountDefect.get());
		}

		var participant = participantService.get(WebUtil.getParticipantId())
				.orElseThrow(() -> new ValidationException("Invalid participant"));

		long activeCount = repository.countByClientIdAndStatusIn(WebUtil.getParticipantId(), NON_TERMINAL_STATUSES);
		if (activeCount >= systemSettingService.getMaxBeneficiariesPerClient()) {
			throw new ValidationException(String.format(
					"Maximum number of beneficiaries (%d) reached. Please archive unused beneficiaries.",
					systemSettingService.getMaxBeneficiariesPerClient()));
		}

		if (repository.existsByClientIdAndAccountNumberAndTypeAndCurrencyAndStatusIn(
				WebUtil.getParticipantId(), beneficiary.getAccountNumber(), beneficiary.getType(),
				beneficiary.getCurrency(), NON_TERMINAL_STATUSES)) {
			throw new ValidationException("A beneficiary with this account number, type and currency already exists");
		}

		return participant;
	}

	/**
	 * Soft validation for save-from-transaction path (returns response DTO on violation instead of throwing).
	 * Returns empty if validation passes.
	 */
	@SneakyThrows
	private Optional<ActionResponseDto> validateForTransactionSave(Beneficiary beneficiary) {

		if (!WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION))) {
			throw new ValidationException("You do not have permission to create beneficiaries");
		}

		long activeCount = repository.countByClientIdAndStatusIn(WebUtil.getParticipantId(), NON_TERMINAL_STATUSES);
		if (activeCount >= systemSettingService.getMaxBeneficiariesPerClient()) {
			log.warn("Beneficiary limit reached for client {}, skipping save-as-beneficiary", WebUtil.getParticipantId());
			return Optional.of(ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Maximum number of beneficiaries reached")
					.build());
		}

		if (repository.existsByClientIdAndAccountNumberAndTypeAndCurrencyAndStatusIn(
				WebUtil.getParticipantId(), beneficiary.getAccountNumber(), beneficiary.getType(),
				beneficiary.getCurrency(), NON_TERMINAL_STATUSES)) {
			log.info("Duplicate beneficiary skipped for client {}, account {}", WebUtil.getParticipantId(), beneficiary.getAccountNumber());
			return Optional.of(ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Beneficiary already exists for this account")
					.build());
		}

		return Optional.empty();
	}

	@SneakyThrows
	private void validateBeneficiaryFields(Beneficiary beneficiary) {

		// Validate INTERNAL accounts via account inquiry
		if (beneficiary.getType() == BeneficiaryType.INTERNAL_TRANSFER) {
			var currency = beneficiary.getCurrency() != null
				? beneficiary.getCurrency() : Currency.USD;
		var accountDetails = transactionService.getAccountDetails(
				beneficiary.getAccountNumber(), Optional.of(currency));
			if (accountDetails == null || !"000".equals(accountDetails.getResponseCode())) {
				throw new ValidationException("Invalid account number");
			}
			if (!StringUtils.hasText(beneficiary.getAccountName())) {
				var name = String.join(" ",
						StringUtils.hasText(accountDetails.getFirstName()) ? accountDetails.getFirstName() : "",
						StringUtils.hasText(accountDetails.getLastName()) ? accountDetails.getLastName() : "").trim();
				beneficiary.setAccountName(StringUtils.hasText(name) ? name : accountDetails.getAccountNumber());
			}
		}

		// Validate external bank-transfer required fields — RTGS and ZIPIT both carry a beneficiary bank
		if (beneficiary.getType() == BeneficiaryType.RTGS_TRANSFER
				|| beneficiary.getType() == BeneficiaryType.ZIPIT_TRANSFER) {
			var label = beneficiary.getType() == BeneficiaryType.ZIPIT_TRANSFER ? "ZIPIT" : "RTGS";
			if (!StringUtils.hasText(beneficiary.getBankId())) {
				throw new ValidationException("Bank is required for " + label + " beneficiary");
			}
			// RTGS also requires an account name; ZIPIT does not — the destination bank resolves it.
			if (beneficiary.getType() == BeneficiaryType.RTGS_TRANSFER
					&& !StringUtils.hasText(beneficiary.getAccountName())) {
				throw new ValidationException("Account name is required for RTGS beneficiary");
			}
		}
	}

	// Resolves bank name + swift code for external bank-transfer beneficiaries (RTGS, ZIPIT) from the
	// full bank list; a no-op for internal beneficiaries.
	private void enrichBankDetails(Beneficiary beneficiary) {
		if ((beneficiary.getType() == BeneficiaryType.RTGS_TRANSFER
				|| beneficiary.getType() == BeneficiaryType.ZIPIT_TRANSFER)
				&& StringUtils.hasText(beneficiary.getBankId())) {
			var banks = authProfileService.getBanksByTranType(Optional.empty());
			if (banks != null) {
				banks.stream()
						.filter(bank -> bank.getBin().equals(beneficiary.getBankId()))
						.findFirst()
						.ifPresent(bank -> {
							beneficiary.setBankName(bank.getName());
							beneficiary.setSwiftCode(bank.getSwiftCode());
						});
			}
		}
	}

	private void notifyApprovers(Beneficiary beneficiary, String participantName, String actionId) {

		var approvers = userService.getClientUsersByPermission(
				beneficiary.getClientId(), SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);

		if (!CollectionUtils.isEmpty(approvers)) {
			var approverEmails = approvers.stream().map(User::getEmail).toArray(String[]::new);
			var notificationContent = getBeneficiaryApprovalRequiredEmailNotification(
					beneficiary, participantName);
			var subject = String.format("Beneficiary Approval Needed | %s [%s]",
					WebUtil.getParticipantName(),
					org.apache.commons.lang3.StringUtils.substring(actionId, 0, 4));
			notificationService.sendEmail(approverEmails, subject, notificationContent, true);
		}
	}

	@Override
	public JpaCrudRepository<Beneficiary> getRepository() {
		return repository;
	}
}
