package zw.co.innbucks.online.banking.service.impl;

import java.math.BigDecimal;

import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import org.springframework.transaction.annotation.Transactional;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.ListUtils;
import org.springframework.beans.BeanUtils;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.util.SerializationUtils;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.dto.AccountDetailsDto;
import zw.co.innbucks.core.dto.BalanceDto;
import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.core.dto.enums.AdditionalDataTag;
import zw.co.innbucks.core.dto.enums.Channel;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.dto.enums.ExtendedTypeDto;
import zw.co.innbucks.core.dto.enums.MessageType;
import zw.co.innbucks.core.dto.enums.PaymentTypeDto;
import zw.co.innbucks.core.dto.enums.TransactionTypeDto;
import zw.co.innbucks.core.dto.profile.BalanceInquiryResponse;
import zw.co.innbucks.core.exception.ResourceNotFoundException;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.core.rest.client.BankersRealmClient;
import zw.co.innbucks.core.rest.client.UtilityAggregatorClient;
import zw.co.innbucks.core.rest.client.VeenguClient;
import zw.co.innbucks.core.util.TransactionUtil;
import zw.co.innbucks.core.util.Util;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.AccountInquiryResponseDto;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.BatchTransactionSummary;
import zw.co.innbucks.online.banking.domain.dto.OnlineBankingActivity;
import zw.co.innbucks.online.banking.domain.dto.RtgsCsvLine;
import zw.co.innbucks.online.banking.domain.dto.TransactionSummary;
import zw.co.innbucks.online.banking.domain.dto.TransferCsvLive;
import zw.co.innbucks.online.banking.domain.enums.BeneficiaryStatus;
import zw.co.innbucks.online.banking.domain.model.Beneficiary;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.BeneficiaryType;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.BatchEntryValidationMode;
import zw.co.innbucks.online.banking.domain.enums.BatchType;
import zw.co.innbucks.online.banking.domain.enums.DebitMode;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.NotificationStatus;
import zw.co.innbucks.online.banking.domain.enums.OwnerType;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.enums.ReviewResourceType;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.util.MsisdnUtil;
import zw.co.innbucks.online.banking.domain.model.Batch;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.domain.model.TtRequest;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.repository.TransactionRepository;
import zw.co.innbucks.online.banking.repository.TtRequestRepository;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AttachmentService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.BackOfficeReviewService;
import zw.co.innbucks.online.banking.service.BatchService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.FileExportService;
import zw.co.innbucks.online.banking.service.BeneficiaryService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

import static zw.co.innbucks.core.util.AdditionalDataTags.IMTT_WAIVED;
import static zw.co.innbucks.core.util.AdditionalDataTags.IMTT_WAIVER_REASON;
import static zw.co.innbucks.core.util.AdditionalDataTags.SENDER_FULL_NAME;
import static zw.co.innbucks.core.util.TransactionUtil.isSuccessful;
import static zw.co.innbucks.core.util.TransactionUtil.isWalletAccount;
import static zw.co.innbucks.core.util.TransactionUtil.isWalletTransaction;
import static zw.co.innbucks.core.util.Util.getFormattedMsisdn;
import static zw.co.innbucks.core.util.Util.isMsisdn;
import static zw.co.innbucks.online.banking.domain.enums.ExtendedType.INTERNAL;
import static zw.co.innbucks.online.banking.domain.enums.ExtendedType.RTGS;
import static zw.co.innbucks.online.banking.domain.enums.ExtendedType.TELEGRAPHIC;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.ROLE_CLIENT;
import static zw.co.innbucks.online.banking.domain.enums.TranStatus.AUTH_APPROVED;
import static zw.co.innbucks.online.banking.domain.enums.TranStatus.BULK_DEBIT_APPROVED;
import static zw.co.innbucks.online.banking.domain.enums.TranStatus.BULK_DEBIT_FAILED;
import static zw.co.innbucks.online.banking.domain.enums.TranStatus.ERROR;
import static zw.co.innbucks.online.banking.domain.enums.TranStatus.PENDING_BULK_DEBIT;
import static zw.co.innbucks.online.banking.domain.enums.TranStatus.REJECTED;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getReference;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getTranApprovalRequiredEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getTranEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getTranRejectedEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getTtRequestSubmittedEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.mapTransferType;

@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class TransactionServiceImpl extends AbstractJpaCrudService<Transaction> implements TransactionService {

	protected final BankersRealmClient    bankClient;
	protected final TransactionRepository repository;
	protected final UserService           userService;
	protected final VeenguClient          walletClient;
	protected final ServiceConfig         serviceConfig;
	protected final ActionService         actionService;
	protected final ClientAccountService  accountService;
	protected final FileExportService     fileExportService;
	protected final ParticipantService    participantService;
	protected final NotificationService   notificationService;
	protected final AuthorizationService      authorizationService;
	protected final BeneficiaryService        beneficiaryService;
	protected final UtilityAggregatorClient   utilityAggregatorClient;
	protected final SystemSettingService      systemSettingService;
	protected final TtRequestRepository       ttRequestRepository;
	protected final AttachmentService         attachmentService;
	protected final BackOfficeReviewService   reviewService;

	@Override
	@SneakyThrows
	public Transaction cancelTransaction(String transactionId) {

		//get transaction
		Optional<Transaction> transactionOptional = repository.findFirstByIdAndClientId(transactionId,
				WebUtil.getParticipantId());

		if (transactionOptional.isEmpty()) {
			log.warn("Failed to locate transaction with id: {} for clientId: {}, requestedBy: {}",
					transactionId, WebUtil.getParticipantId(), WebUtil.getUserFullName());
			throw new ResourceNotFoundException("Failed to locate linked transaction");
		}

		var transaction = transactionOptional.get();

		//check if status is valid to be canceled. PARTIALLY_APPROVED is cancellable — partial
		//approvals park the transaction there (TIERED/EXTENDED), and the initiator must still be
		//able to withdraw it mid-approval (cancelBatch allows the same).
		if (TranStatus.INITIATED != transaction.getStatus() && TranStatus.PENDING != transaction.getStatus()
				&& TranStatus.PARTIALLY_APPROVED != transaction.getStatus()) {
			throw new ValidationException("The transaction is no longer eligible for cancellation");
		}

		transaction.setResponseCode("02");
		transaction.setStatus(TranStatus.CANCELLED);
		transaction.setProcessed(LocalDateTime.now());
		transaction.setReference(getReference(transaction));
		transaction.setResponseDescription("Request cancelled by initiator");

		//invalidate queued action to prevent stale approvals
		actionService.getActionByResource(transactionId, WebUtil.getParticipantId())
				.ifPresent(action -> {
					action.setStatus(ActionStatus.CANCELLED);
					actionService.put(action);
				});

		return put(transaction);

	}

	@Override
	public void cancelBatchTransactions(String batchId) {

		repository.cancelBatchTransactions(batchId);
	}

	@Override
	public void syncBatchApproval(Batch batch) {

		if (AUTH_APPROVED == batch.getStatus() || PENDING_BULK_DEBIT == batch.getStatus()) {
			repository.approveBatchTransactions(batch.getId(), batch.getApprovedBy(), batch.getStatus());
		} else if (BULK_DEBIT_APPROVED == batch.getStatus()) {
			repository.approveBulkDebitBatchTransactions(batch.getId(), batch.getStatus(), batch.getDebitReference());
		} else if (BULK_DEBIT_FAILED == batch.getStatus()) {
			//todo set processed date and time here
			repository.failBulkDebitBatchTransactions(batch.getId(), "001", "Bulk Debit Failed");
		} else if (ERROR == batch.getStatus()) {
			//todo set processed date and time here
			repository.failBulkDebitBatchTransactions(batch.getId(), "096",
					"Unexpected error occurred processing bulk debit");
		} else if (REJECTED == batch.getStatus()) {
			repository.rejectBatchTransactions(batch.getId(), batch.getRejectedBy(), batch.getRejectedReason());
		}
	}

	@Override
	public void updateTransactionAsync(Transaction transaction) {
		put(transaction);
	}

	@Override
	public ActionResponseDto initiate(Transaction transaction) {

		var participantOptional = participantService.get(transaction.getClientId());

		if (participantOptional.isEmpty()) {
			log.warn("Failed to locate linked client with clientId: {}, requestedBy: {}",
					transaction.getClientId(), WebUtil.getUserFullName());
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription("Failed to locate linked client")
					.build();
		}

		var participant = participantOptional.get();
		var accountType = "";

		//validate account for clients
		if (WebUtil.hasPermission(String.valueOf(ROLE_CLIENT))) {
			var accountOptional = accountService.getClientAccount(WebUtil.getParticipantId(),
					transaction.getSourceAccountId());

			if (accountOptional.isEmpty()) {
				log.warn("Failed to locate linked account with clientId: {} accountId: {}, requestedBy: {}",
						WebUtil.getParticipantId(), transaction.getSourceAccountId(), WebUtil.getUserFullName());
				return ActionResponseDto.builder()
						.responseCode("06")
						.responseDescription("Failed to locate linked account")
						.build();
			}

			var account = accountOptional.get();

			if (account.isReadOnlyAccount()) {
				log.warn("Attempt to transact with read-only account blocked for clientId: {} accountNumber: {}, requestedBy: {}"
						, WebUtil.getParticipantId(), account.getAccountNumber(), WebUtil.getUserFullName());
				return ActionResponseDto.builder()
						.responseCode("06")
						.responseDescription("Account is read-only and cannot be used for transactions")
						.build();
			}

			transaction.setSourceAccount(account.getAccountNumber());
			accountType = account.getAccountType();

			if ("WALLET".equalsIgnoreCase(accountType)) {
				transaction.setSourceMsisdn(account.getMobileNumber());
			}

		} else {
			transaction.setSourceAccount(transaction.getSourceAccountId());
		}

		validateTransaction(transaction);

		if (TranType.TRANSFER == transaction.getType() && INTERNAL == transaction.getExtendedType()) {
			mapTransferType(transaction, accountType);
		}

		if (TranType.UTILITY == transaction.getType()) {
			enrichUtilityTransaction(transaction);
		}

		// Set sourceAccountName for non-backoffice participants (backoffice sets it manually)
		if (participant.getParticipantType() != ParticipantType.BACK_OFFICE
				&& !StringUtils.hasText(transaction.getSourceAccountName())) {
			transaction.setSourceAccountName(participant.getName());
		}

		// TELEGRAPHIC: stage the TT form data + upload sessions before the persist below —
		// the reload branch replaces the instance, and neither field is column-mapped.
		var stagedTtRequest = transaction.getTtRequest();
		var stagedTtSessionIds = transaction.getAttachmentSessionIds();

		if (!StringUtils.hasText(transaction.getId())) {
			transaction = post(transaction);
		} else {
			var tranOptional = get(transaction.getId());

			if (tranOptional.isEmpty()) {
				return ActionResponseDto.builder()
						.responseCode("06")
						.responseDescription("Failed to locate linked transaction")
						.build();
			} else {
				transaction = tranOptional.get();
			}
		}

		// TELEGRAPHIC: persist the one-to-one form data and bind the uploaded documents in
		// the SAME transaction as the persist above — a failure here (e.g. an expired or
		// policy-violating attachment session) rolls the whole initiation back. The
		// exists-guard keeps a re-initiation of an existing transaction from double-binding.
		if (TELEGRAPHIC == transaction.getExtendedType() && stagedTtRequest != null
				&& ttRequestRepository.findFirstByTransactionId(transaction.getId()).isEmpty()) {
			stagedTtRequest.setTransactionId(transaction.getId());
			ttRequestRepository.saveAndFlush(stagedTtRequest);
			for (String sessionId : stagedTtSessionIds) {
				attachmentService.completeSession(sessionId, OwnerType.TRANSACTION, transaction.getId());
			}
		}

		// Track beneficiary usage if a saved beneficiary was selected
		if (StringUtils.hasText(transaction.getBeneficiaryId())) {
			try {
				beneficiaryService.updateUsage(transaction.getBeneficiaryId());
			} catch (Exception e) {
				log.warn("Failed to update beneficiary usage for beneficiaryId: {}: {}",
						transaction.getBeneficiaryId(), e.getMessage());
			}
		}

		// Save as beneficiary if requested (independent of transaction approval)
		if (transaction.isSaveAsBeneficiary() && StringUtils.hasText(transaction.getBeneficiaryAlias())) {
			try {
				var beneficiary = Beneficiary.builder()
						.name(transaction.getBeneficiaryAlias())
						.type(transaction.getExtendedType() == RTGS
								? BeneficiaryType.RTGS_TRANSFER : BeneficiaryType.INTERNAL_TRANSFER)
						.accountNumber(transaction.getBeneficiaryAccount())
						.accountName(transaction.getBeneficiaryName())
						.bankId(transaction.getBeneficiaryBankId())
						.currency(transaction.getCurrency() != null
								? transaction.getCurrency() : Currency.USD)
						.clientId(WebUtil.getParticipantId())
						.initiatedBy(WebUtil.getUserId())
						.initiatorName(WebUtil.getUserFullName())
						.status(BeneficiaryStatus.INITIATED)
						.usageCount(0)
						.build();
				beneficiaryService.createFromTransaction(beneficiary);
			} catch (Exception e) {
				log.warn("Failed to save beneficiary from transaction: {}", e.getMessage());
			}
		}

		//initiate action
		var queuedAction = QueuedAction.builder()
				.action(Action.TRANSACTION)
				.status(ActionStatus.PENDING)
				.createdBy(WebUtil.getUserId())
				.resourceId(transaction.getId())
				.clientId(WebUtil.getParticipantId())
				.build();

		var actionResponse = authorizationService.initiateAction(
				queuedAction, transaction.getAmount(), transaction.getCurrency());

		if ("00".equalsIgnoreCase(actionResponse.getResponseCode())) {

			transaction.setStatus(TranStatus.INITIATED);
			transaction.setResponseDescription("Request initiated and now pending authorization");

			if (AuthType.SIMPLE == participant.getAuthType()) {
				return authorizationService.initiateActionApproval(queuedAction);
			} else {
				transaction.setResponseCode("003");
				transaction.setResponseDescription("Request initiated and is now pending authorization");
				put(transaction);

				// Get approvers based on who initiated and send notification
				boolean isBackOfficeInitiated = WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_BACK_OFFICE));
				List<User> approvers;
				if (isBackOfficeInitiated) {
					// Segregated: Teller → Teller Supervisor, Operations → Operations Supervisor
					if (WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_BACK_OFFICE_TELLER))) {
						approvers = userService.getClientUsersByPermission(
								WebUtil.getParticipantId(), SystemPermission.ROLE_BACK_OFFICE_TELLER_SUPERVISOR);
					} else if (WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_BACK_OFFICE_OPERATIONS_OFFICER))) {
						approvers = userService.getClientUsersByPermission(
								WebUtil.getParticipantId(), SystemPermission.ROLE_BACK_OFFICE_OPERATIONS_SUPERVISOR);
					} else {
						approvers = Collections.emptyList();
					}
				} else {
					approvers = userService.getClientUsersByPermission(participant.getId(),
							SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);
				}

				if (!CollectionUtils.isEmpty(approvers)) {
					var approverEmails = approvers.stream().map(User::getEmail).toArray(String[]::new);
					var notificationContent = getTranApprovalRequiredEmailNotification(transaction,
							participant.getName());
					var subject = String.format("Transaction Approval Needed for Your Online Banking | %s [%s]",
							WebUtil.getParticipantName(),
							org.apache.commons.lang3.StringUtils.substring(queuedAction.getId(), 0, 4));
					notificationService.sendEmail(approverEmails, subject, notificationContent, true);
				}

				return ActionResponseDto.builder()
						.resourceId(transaction.getId())
						.responseCode(transaction.getResponseCode())
						.twoFactorAuthEnabled(actionResponse.isTwoFactorAuthEnabled())
						.responseDescription("Your transaction has been successfully initiated and is now pending " +
								"authorization from another user.")
						.build();
			}

		} else {

			transaction.setResponseDescription(actionResponse.getResponseDescription());
			transaction.setStatus(TranStatus.ERROR);

			put(transaction);
			return actionResponse;
		}
	}

	@SneakyThrows
	@Override
	public ActionResponseDto initiateApproval(String transactionId) {

		//todo get transactions by clientId
		var tranOptional = get(transactionId);

		if (tranOptional.isEmpty()) {
			log.warn("Failed to locate transaction with id: {} for clientId: {}, requestedBy: {}",
					transactionId, WebUtil.getParticipantId(), WebUtil.getUserFullName());
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription("Failed to locate linked transaction")
					.build();
		}

		var transaction = tranOptional.get();

		//validate tran status
		if (TranStatus.INITIATED != transaction.getStatus() && TranStatus.PENDING != transaction.getStatus()
				&& TranStatus.PARTIALLY_APPROVED != transaction.getStatus()) {
			throw new ValidationException("The transaction is no longer eligible for approval");
		}

		var queuedActionOptional = actionService.getActionByResource(transaction.getId(), WebUtil.getParticipantId());

		if (queuedActionOptional.isEmpty()) {
			log.warn("Failed to locate linked action for resourceId: {} linked to clientId: {}, requestedBy: {}",
					transaction.getId(), WebUtil.getParticipantId(), WebUtil.getUserFullName());
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription("Failed to locate linked request")
					.build();
		}

		return authorizationService.initiateActionApproval(queuedActionOptional.get());
	}

	@Override
	public Transaction processApproval(ActionApprovalRequest request) {

		//verify queued action exist
		Optional<QueuedAction> queuedActionOptional;
		var isBatchTran = StringUtils.hasText(request.getResourceId())
				&& StringUtils.hasText(request.getResourceEntryId());

		if (ApprovalStatus.APPROVED == request.getStatus()) {
			queuedActionOptional = actionService.get(request.getActionId());
		} else {
			queuedActionOptional = actionService.getActionByResource(request.getResourceId(),
					WebUtil.getParticipantId());
		}

		if (queuedActionOptional.isEmpty()) {
			log.warn("Failed to locate linked action for resourceId: {} linked to clientId: {}, requestedBy: {}",
					request.getResourceId(), WebUtil.getParticipantId(), WebUtil.getUserFullName());
			return Transaction.builder()
					.responseCode("04")
					.responseDescription("Failed to locate linked request")
					.build();
		}

		var queuedAction = queuedActionOptional.get();
		queuedAction.setResourceEntry(isBatchTran);
		var transactionOptional = isBatchTran ?
				repository.findFirstByIdAndBatchIdAndClientId(request.getResourceEntryId(),
						queuedAction.getResourceId(),
						queuedAction.getClientId()) :
				repository.findFirstByIdAndClientId(queuedAction.getResourceId(), queuedAction.getClientId());

		if (transactionOptional.isEmpty()) {
			log.warn("Failed to locate transaction with id: {} for clientId: {}, requestedBy: {}",
					queuedAction.getResourceId(), WebUtil.getParticipantId(), WebUtil.getUserFullName());
			return Transaction.builder()
					.responseCode("06")
					.responseDescription("Failed to locate linked transaction")
					.build();
		}

		var transaction = transactionOptional.get();

		if (transaction.getStatus() != TranStatus.INITIATED &&
				transaction.getStatus() != TranStatus.PARTIALLY_APPROVED) {
			log.warn("Attempted approval on transaction {} in non-approvable status {}", transaction.getId(), transaction.getStatus());
			return Transaction.builder()
					.responseCode("06")
					.responseDescription("Transaction is no longer eligible for approval")
					.build();
		}

		//authorize request
		var authResponse = authorizationService.authorizeAction(request, queuedAction);

		if (authResponse.getResponseCode().equalsIgnoreCase("00")) {
			//approved
			transaction.setApprovedBy(WebUtil.prependCurrentUser(transaction.getApprovedBy()));
			put(transaction);
			return processApprovedTransaction(transaction);
		} else if (authResponse.getResponseCode().equalsIgnoreCase("01")) {
			//partially approved
			transaction.setApprovedBy(WebUtil.prependCurrentUser(transaction.getApprovedBy()));
			// Reflect the partial state on the resource itself — siblings (Beneficiary/StandingOrder/
			// ServiceRequest) already do this. Without it the transaction sat in INITIATED through
			// every partial approval, so status-based queries/jobs/UI badges misread it. Already an
			// approvable resting status (see eligibility checks above).
			transaction.setStatus(TranStatus.PARTIALLY_APPROVED);
			transaction.setResponseCode(authResponse.getResponseCode());
			// Viewer-neutral wording — this is stored and shown to EVERY viewer of the details
			// page, not just the approver who acted ("from another user" misleads the final
			// approver). Matches the ServiceRequest phrasing.
			transaction.setResponseDescription("Transaction partially approved and pending final authorization");
			put(transaction);
			return transaction;
		} else if (authResponse.getResponseCode().equalsIgnoreCase("02")) {
			//rejected
			transaction.setRejectedBy(WebUtil.prependCurrentUser(transaction.getRejectedBy()));
			transaction.setStatus(REJECTED);
			transaction.setRejectedReason(request.getMessage());
			transaction.setProcessed(LocalDateTime.now());
			transaction.setReference(getReference(transaction));
			transaction.setResponseCode(authResponse.getResponseCode());
			transaction.setResponseDescription(authResponse.getResponseDescription());
			put(transaction);

			var initiatorOptional = userService.get(transaction.getInitiatedBy());

			if (initiatorOptional.isPresent() && !isBatchTran) {
				var notificationContent = getTranRejectedEmailNotification(transaction);
				var subject = String.format("Your Transaction Has Been Rejected on Online Banking | %s [%s]",
						WebUtil.getParticipantName(), Util.getRandomText(5));
				notificationService.sendEmail(new String[]{initiatorOptional.get().getEmail()}, subject,
						notificationContent, true);
			}
		}

		return Transaction.builder()
				.responseCode(authResponse.getResponseCode())
				.responseDescription(authResponse.getResponseDescription())
				.build();
	}

	private static final BigDecimal PAYMENT_MIN_AMOUNT = new BigDecimal("0.50");
	private static final BigDecimal PAYMENT_MAX_AMOUNT = new BigDecimal("500");

	@SneakyThrows
	private void validateTransaction(Transaction transaction) {
		if (transaction.getAmount() == null || transaction.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
			throw new ValidationException("Amount must be greater than 0");
		}

		if (ExtendedType.PAYMENT == transaction.getExtendedType()
				&& TranType.UTILITY == transaction.getType()
				&& !"ZIMRA".equalsIgnoreCase(transaction.getProvider())) {
			if (transaction.getAmount().compareTo(PAYMENT_MIN_AMOUNT) < 0) {
				throw new ValidationException("Minimum payment amount is $0.50");
			}
			if (transaction.getAmount().compareTo(PAYMENT_MAX_AMOUNT) > 0) {
				throw new ValidationException("Maximum payment amount is $500.00");
			}
		}

		systemSettingService.validateAccountBranch(transaction.getSourceAccountBranch());

		if (TELEGRAPHIC == transaction.getExtendedType()) {
			validateTelegraphicTransfer(transaction);
		}
	}

	// 8 or 11 characters: 6 letters (bank + country) then alphanumeric location/branch.
	private static final Pattern SWIFT_PATTERN =
			Pattern.compile("^[A-Z]{6}[A-Z0-9]{2}([A-Z0-9]{3})?$");

	@SneakyThrows
	private void validateTelegraphicTransfer(Transaction transaction) {

		var ttRequest = transaction.getTtRequest();
		if (ttRequest == null) {
			throw new ValidationException("Telegraphic transfer details are required");
		}
		if (!StringUtils.hasText(transaction.getBeneficiaryName())) {
			throw new ValidationException("Beneficiary name is required");
		}
		if (!StringUtils.hasText(transaction.getBeneficiaryAccount())) {
			throw new ValidationException("Beneficiary account or IBAN is required");
		}
		if (!StringUtils.hasText(transaction.getBeneficiaryBankName())) {
			throw new ValidationException("Beneficiary bank is required");
		}
		validateSwiftCode(transaction.getBeneficiaryBankSwiftCode(), "Beneficiary bank SWIFT code");
		if (!StringUtils.hasText(ttRequest.getBeneficiaryCountry())
				|| !StringUtils.hasText(ttRequest.getBeneficiaryTown())) {
			// Structured minimum per ISO 20022/FATF R16 — country + town, never one free-text blob.
			throw new ValidationException("Beneficiary country and town are required");
		}
		if (!StringUtils.hasText(ttRequest.getPurposeOfPayment())) {
			throw new ValidationException("Purpose of payment is required");
		}
		if (ttRequest.getChargeType() == null) {
			throw new ValidationException("Charge type is required");
		}
		if (ttRequest.getPaymentType() == null) {
			throw new ValidationException("Payment type is required");
		}
		if (!StringUtils.hasText(ttRequest.getDestinationCurrency())
				|| serviceConfig.getTtSupportedCurrencies().stream()
						.noneMatch(c -> c.equalsIgnoreCase(ttRequest.getDestinationCurrency()))) {
			throw new ValidationException("Destination currency is not supported for telegraphic transfers");
		}
		if (StringUtils.hasText(ttRequest.getPurposeCode())
				&& !CollectionUtils.isEmpty(serviceConfig.getTtPurposeCodes())
				&& serviceConfig.getTtPurposeCodes().stream()
						.noneMatch(c -> c.equalsIgnoreCase(ttRequest.getPurposeCode()))) {
			throw new ValidationException("Purpose code is not recognised");
		}
		if (ttRequest.isHasIntermediaryBank()) {
			if (!StringUtils.hasText(ttRequest.getIntermediaryBankName())) {
				throw new ValidationException("Intermediary bank is required");
			}
			validateSwiftCode(ttRequest.getIntermediaryBankSwiftCode(), "Intermediary bank SWIFT code");
			if (ttRequest.getIntermediaryBankSwiftCode()
					.equalsIgnoreCase(transaction.getBeneficiaryBankSwiftCode())) {
				throw new ValidationException("Intermediary bank must differ from the beneficiary bank");
			}
		}
		if (CollectionUtils.isEmpty(transaction.getAttachmentSessionIds())) {
			throw new ValidationException("At least one supporting document is required");
		}
	}

	@SneakyThrows
	private void validateSwiftCode(String swiftCode, String fieldLabel) {
		if (!StringUtils.hasText(swiftCode)) {
			throw new ValidationException(fieldLabel + " is required");
		}
		if (!SWIFT_PATTERN.matcher(swiftCode.trim().toUpperCase()).matches()) {
			throw new ValidationException(fieldLabel + " is invalid. Must be 8 or 11 characters.");
		}
	}

	/** TT Email #1 — fires once the request lands in the back-office review queue. */
	private void notifyBackOfficeTtRequest(Transaction transaction, String participantName) {

		if (!serviceConfig.isTtNotificationsEnabled()
				|| CollectionUtils.isEmpty(serviceConfig.getTtNotificationRecipients())) {
			log.warn("TT notifications disabled or no recipients configured — back office NOT emailed for {}",
					transaction.getId());
			return;
		}

		var subject = String.format("New Telegraphic Transfer Request - %s", transaction.getReference());
		var content = getTtRequestSubmittedEmailNotification(transaction, participantName);
		notificationService.sendEmail(
				serviceConfig.getTtNotificationRecipients().toArray(String[]::new),
				serviceConfig.getTtNotificationCcRecipients().toArray(String[]::new),
				subject, content, true);
	}

	@SneakyThrows
	private void enrichUtilityTransaction(Transaction transaction) {

		// ZIMRA and other non-airtime providers: provider is set from the frontend
		if (StringUtils.hasText(transaction.getProvider())
				&& !"Econet".equalsIgnoreCase(transaction.getProvider())
				&& !"NetOne".equalsIgnoreCase(transaction.getProvider())) {

			if (!StringUtils.hasText(transaction.getBeneficiaryAccount())) {
				throw new ValidationException("Beneficiary account is required");
			}

			var product = transaction.getProviderProduct();
			if ("DOMESTIC_TAX".equalsIgnoreCase(product)) {
				var taxpayerName = StringUtils.hasText(transaction.getBeneficiaryName())
						? transaction.getBeneficiaryName() : "";
				transaction.setNarration(String.format("%s %s Domestic Tax",
						transaction.getBeneficiaryAccount(), taxpayerName).replaceAll("\\s+", " ").trim());
			} else if ("CUSTOMS_DUTY".equalsIgnoreCase(product)) {
				var assessmentNumber = transaction.getBeneficiaryAccount().toUpperCase();
				if (!assessmentNumber.matches("^[A-Z]+\\d+-[A-Z]+-\\d+$")) {
					throw new ValidationException("Invalid assessment number format. Expected: C237-ZWBB-2026");
				}
				transaction.setBeneficiaryAccount(assessmentNumber);
				transaction.setNarration(String.format("%s Customs Duty", assessmentNumber));
			} else {
				transaction.setNarration(String.format("%s Payment - %s", transaction.getProvider(), transaction.getBeneficiaryAccount()));
			}
			return;
		}

		// Airtime flow
		var normalizedMsisdn = MsisdnUtil.normalize(transaction.getBeneficiaryAccount());

		if (!MsisdnUtil.isValid(normalizedMsisdn)) {
			throw new ValidationException("Invalid phone number. Supported: Econet (077/078) and NetOne (071)");
		}

		var provider = MsisdnUtil.resolveProvider(normalizedMsisdn);
		transaction.setBeneficiaryAccount(normalizedMsisdn);
		transaction.setProvider(provider);
		transaction.setNarration(String.format("Airtime purchase for %s", normalizedMsisdn));

		// Validate provider product for providers with fixed product catalogues
		var products = serviceConfig.getAirtimeProducts().get(provider);
		if (products != null && !products.isEmpty()) {
			var selectedProduct = products.stream()
					.filter(p -> p.getName().equals(transaction.getProviderProduct()))
					.findFirst()
					.orElseThrow(() -> new ValidationException("Invalid airtime product selected"));

			// Ensure amount matches the selected product price (cents → dollars)
			var expectedAmount = new BigDecimal(selectedProduct.getPrice()).movePointLeft(2);
			if (expectedAmount.compareTo(transaction.getAmount()) != 0) {
				throw new ValidationException("Amount does not match the selected product");
			}
		}
	}

	@Override
	@Transactional(readOnly = true)
	public List<Transaction> getTransactions(TranType type, ExtendedType extendedType, LocalDateTime startDateTime,
	                                         LocalDateTime endDateTime) {

		return repository.findAllByTypeAndExtendedTypeAndResponseCodeAndProcessedBetween(type, extendedType, "000",
				startDateTime, endDateTime);
	}

	@Override
	@Transactional(readOnly = true)
	public List<Transaction> getPayrollTransactions(LocalDateTime startDateTime, LocalDateTime endDateTime) {

		return repository.findAllByTypeAndResponseCodeAndProcessedBetweenAndImttWaiverReason(TranType.TRANSFER, "000"
				, startDateTime, endDateTime, "Salaries Payment");
	}

	@Override
	@Transactional(readOnly = true)
	public List<Transaction> getProcessedTransactions(LocalDateTime startDateTime, LocalDateTime endDateTime) {

		return repository.findAllByStatusAndProcessedBetween(TranStatus.COMPLETED, startDateTime, endDateTime);
	}

	@Override
	@Transactional(readOnly = true)
	public List<OnlineBankingActivity> getOnlineBankingActivity(String accountType) {

		return repository.getOnlineBankingActivity(accountType);
	}

	@Override
	@Transactional(readOnly = true)
	public List<Transaction> getClientBatchTransactions(String clientId, String batchId) {

		return repository.findAllByClientIdAndBatchIdOrderByCreatedDesc(clientId, batchId);
	}

	@Override
	@Transactional(readOnly = true)
	public List<Transaction> getClientFailedBatchTransactions(String clientId, String batchId) {

		return repository.findAllByClientIdAndBatchIdAndResponseCodeNotOrderByCreatedDesc(clientId, batchId,
				"000");
	}

	@Override
	@Transactional(readOnly = true)
	public List<Transaction> getPendingBatchTransactions(int limit, List<TranStatus> statuses,
	                                                     List<ExtendedType> types) {

		return repository.findAllByBatchIdNotNullAndStatusInAndExtendedTypeInOrderByCreatedAsc(statuses,
				types, PageRequest.of(0, limit));
	}

	@Override
	@Transactional(readOnly = true)
	public List<Transaction> getPendingSwiftTransactions(int limit) {

		return repository.findAllByTypeAndExtendedTypeAndStatusAndResponseCodeAndNotificationStatus(
				TranType.TRANSFER, RTGS, TranStatus.COMPLETED, "000", NotificationStatus.PENDING,
				PageRequest.of(0, limit));
	}

	@Override
	@Transactional(readOnly = true)
	public BatchTransactionSummary getBatchTransactionSummary(String clientId, String batchId) {

		return repository.getBatchTransactionSummary(clientId, batchId);
	}

	@Override
	public void postBatchTransactions(Batch batch, String sourceAccountType, BatchService batchService) {

		// Use batch sourceAccountName (set by back office frontend), fall back to participant name for clients
		String sourceAccountName = StringUtils.hasText(batch.getSourceAccountName())
				? batch.getSourceAccountName()
				: resolveSourceAccountName(batch.getClientId());

		// Multi-source always requires PENDING_VERIFICATION to resolve source account names.
		// PRE_APPROVAL also requires PENDING_VERIFICATION for beneficiary verification.
		boolean needsVerification = batch.isMultiSourceAccount()
				|| BatchEntryValidationMode.PRE_APPROVAL == batch.getEntryValidationMode();

		if (BatchType.INTERNAL_TRANSFER == batch.getType()) {
			var batchEntries = batch.getInternalTransferEntries();
			var tranStatus = needsVerification ? TranStatus.PENDING_VERIFICATION : TranStatus.INITIATED;

			var transactions = batchEntries.stream()
					.filter(TransferCsvLive::isValidRequest)
					.map(batchEntry -> {
				String entrySourceAccount = batch.isMultiSourceAccount()
						? batchEntry.getSourceAccount()
						: batch.getSourceAccount();

				var transaction = Transaction.builder()
						.batchId(batch.getId())
						.debitMode(batch.getDebitMode())
						.initiatedBy(batch.getInitiatedBy())
						.initiatorName(batch.getInitiatorName())
						.clientId(batch.getClientId())
						.currency(batch.getCurrency())
						.status(tranStatus)
						.sourceAccount(entrySourceAccount)
						.sourceAccountName(batch.isMultiSourceAccount() ? null : sourceAccountName)
						.imttWaived(batch.isImttWaived())
						.imttWaiverReason(batch.getImttWaiverReason())
						.beneficiaryDetailsOnStatement(batch.isBeneficiaryDetailsOnStatement())
						.type(TranType.TRANSFER)
						.extendedType(INTERNAL)
						.build();

				BeanUtils.copyProperties(batchEntry, transaction, "sourceAccount");
				mapTransferType(transaction, sourceAccountType);
				return transaction;
			}).toList();

			saveBatchTransactions(transactions);

		} else if (BatchType.RTGS_TRANSFER == batch.getType()) {
			var batchEntries = batch.getRtgsTransferEntries();
			var tranStatus = needsVerification ? TranStatus.PENDING_VERIFICATION : TranStatus.INITIATED;

			var transactions = batchEntries.stream()
					.filter(RtgsCsvLine::isValidRequest)
					.map(batchEntry -> {
				String entrySourceAccount = batch.isMultiSourceAccount()
						? batchEntry.getSourceAccount()
						: batch.getSourceAccount();

				var transaction = Transaction.builder()
						.batchId(batch.getId())
						.debitMode(batch.getDebitMode())
						.clientId(batch.getClientId())
						.initiatedBy(batch.getInitiatedBy())
						.initiatorName(batch.getInitiatorName())
						.beneficiaryBankName(batchEntry.getBeneficiaryBank())
						.currency(batch.getCurrency())
						.status(tranStatus)
						.sourceAccount(entrySourceAccount)
						.sourceAccountName(batch.isMultiSourceAccount() ? null : sourceAccountName)
						.imttWaived(batch.isImttWaived())
						.imttWaiverReason(batch.getImttWaiverReason())
						.beneficiaryDetailsOnStatement(batch.isBeneficiaryDetailsOnStatement())
						.type(TranType.TRANSFER)
						.extendedType(RTGS)
						.build();

				BeanUtils.copyProperties(batchEntry, transaction, "sourceAccount");
				return transaction;
			}).toList();

			saveBatchTransactions(transactions);
		}

		batch.setStatus(needsVerification ? TranStatus.PENDING_VERIFICATION : TranStatus.INITIATED);
		batchService.put(batch);

	}

	/**
	 * Saves batch transactions in chunks using saveAll for JDBC batching efficiency.
	 * Partitions to avoid excessively large persistence contexts.
	 */
	private void saveBatchTransactions(List<Transaction> transactions) {

		var partitions = ListUtils.partition(transactions, serviceConfig.getPartitionSize());
		for (var partition : partitions) {
			repository.saveAll(partition);
		}
		repository.flush();
	}

	@Override
	@Transactional(readOnly = true)
	public List<Transaction> getFailedTransactions(LocalDateTime createdAfter) {

		DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
		String simpleDate = createdAfter.format(formatter);
		return repository.getFailedTransactions(simpleDate);
	}

	@Override
	@Transactional(readOnly = true)
	public List<TransactionSummary> getTransactionSummary(LocalDateTime startDate, LocalDateTime endDate) {
		return repository.getTransactionSummary(startDate, endDate);
	}

	@Override
	public AccountInquiryResponseDto getAccountDetailsForLinking(String accountNumber, String clientId,
	                                                            Optional<Currency> currencyOptional) {

		// TEMP: upstream business-wallet inquiry is broken. Synthesize a response so back office
		// can still link these accounts. Back office verifies details manually for now.
		// Remove the flag (and this branch) once upstream is fixed.
		if (serviceConfig.isMockBusinessWalletAccountInquiry() && StringUtils.hasText(accountNumber)
				&& accountNumber.startsWith("200")) {

			log.warn("Mocking account inquiry for business wallet account {} (mockBusinessWalletAccountInquiry=true)",
					accountNumber);

			var mockResponse = AccountInquiryResponseDto.builder()
					.responseCode("000")
					.responseDescription("Approved or completed successfully")
					.build();
			mockResponse.setAccountNumber(accountNumber);
			mockResponse.setType("WALLET");
			mockResponse.setCurrency(Currency.USD);

			if (StringUtils.hasText(clientId)) {
				participantService.get(clientId)
						.ifPresent(p -> mockResponse.setFirstName(p.getName()));
			}

			return mockResponse;
		}

		return getAccountDetails(accountNumber, currencyOptional);
	}

	@Override
	@Cacheable(value = "account-inquiry",
			key = "#accountNumber + '-' + (#currencyOptional.isPresent() ? #currencyOptional.get().name() : 'NONE')",
			unless = "#result == null || !'000'.equals(#result.responseCode)")
	public AccountInquiryResponseDto getAccountDetails(String accountNumber, Optional<Currency> currencyOptional) {

		var tranRequest = TransactionDto.builder()
				.sourceAccount(accountNumber)
				.paymentType(PaymentTypeDto.NONE)
				.messageType(MessageType.REQUEST)
				.reference(TransactionUtil.getStan())
				.participantId(serviceConfig.getBankToWalletParticipantId())
				.transactionType(TransactionTypeDto.ACCOUNT_ENQUIRY)
				.additionalData(new HashMap<>())
				.build();

		currencyOptional.ifPresent(tranRequest::setCurrency);

		if (isMsisdn(accountNumber)) {
			tranRequest.setSourceAccount(null);
			tranRequest.setMsisdn(getFormattedMsisdn(accountNumber));
		}

		var tranResponse = processRequest(tranRequest, Optional.empty());
		var response = AccountInquiryResponseDto.builder()
				.responseCode(tranResponse.getResponseCode())
				.responseDescription(tranResponse.getResponseDescription())
				.build();

		if (isSuccessful(tranResponse)) {
			var accountDetails = Util.fromJsonMap((LinkedHashMap) tranResponse.getAdditionalData().
					get(AdditionalDataTag.ACCOUNT_DETAIL), AccountDetailsDto.class);
			BeanUtils.copyProperties(accountDetails, response);
		}

		return response;
	}

	@Override
	public BalanceInquiryResponse getAccountBalance(ClientAccount clientAccount) {

		var tranRequest = TransactionDto.builder()
				.paymentType(PaymentTypeDto.ACCOUNT)
				.currency(clientAccount.getCurrency())
				.sourceAccount(clientAccount.getAccountNumber())
				.currency(clientAccount.getCurrency())
				.messageType(MessageType.REQUEST)
				.reference(TransactionUtil.getStan())
				.transactionType(TransactionTypeDto.BALANCE_ENQUIRY)
				.additionalData(new HashMap<>())
				.build();

		var tranResponse = processRequest(tranRequest, Optional.empty());

		if (isSuccessful(tranResponse)) {

			BalanceDto balanceDto =
					Util.fromJsonMap((LinkedHashMap) tranResponse.getAdditionalData().
							get(AdditionalDataTag.BALANCE), BalanceDto.class);

			balanceDto.setAvailableBalance(TransactionUtil.getAmountInMajorCurrency(balanceDto.getAvailableBalance()));
			balanceDto.setLedgerBalance(TransactionUtil.getAmountInMajorCurrency(balanceDto.getLedgerBalance()));

			return BalanceInquiryResponse.builder()
					.responseCode("00")
					.responseDescription("Approved or completed successfully")
					.reference(tranResponse.getUpstreamReference())
					.balance(balanceDto)
					.build();
		}

		return BalanceInquiryResponse.builder().responseCode("02").responseCode(tranResponse.getResponseDescription()).build();
	}

	@Override
	public TransactionDto processRequest(TransactionDto tranRequest, Optional<Transaction> persistedTransOptional) {

		tranRequest.setChannel(Channel.WEB);
		switch (tranRequest.getTransactionType()) {
			case ACCOUNT_ENQUIRY -> {
				if (isMsisdn(tranRequest.getMsisdn()) || isWalletAccount(tranRequest.getSourceAccount())) {
					return walletClient.postTransaction(tranRequest);
				}
			}
			case ENQUIRY, BALANCE_ENQUIRY -> {
				if (isWalletTransaction(tranRequest.getSourceAccount(), tranRequest.getCurrency())) {
					return walletClient.postTransaction(tranRequest);
				}
			}
			case TRANSFER -> {
				if (ExtendedTypeDto.RTGS == tranRequest.getExtendedType()) {
					if (isWalletTransaction(tranRequest.getSourceAccount(), tranRequest.getCurrency())) {
						var request = SerializationUtils.clone(tranRequest);
						request.setTransactionType(TransactionTypeDto.PAYMENT);
						request.setDestinationAccount(serviceConfig.getWalletToRtgsSuspense());
						return walletClient.postTransaction(request);
					}


				} else if (ExtendedTypeDto.INTERNAL == tranRequest.getExtendedType()) {
					if (isWalletTransaction(tranRequest.getSourceAccount(), tranRequest.getCurrency())) {
						var request = SerializationUtils.clone(tranRequest);
						request.setTransactionType(TransactionTypeDto.PAYMENT);
						request.setExtendedType(ExtendedTypeDto.NONE);
						return walletClient.postTransaction(request);
					}

					if (persistedTransOptional.isPresent()) {
						var persistedTransaction = persistedTransOptional.get();
						if (DebitMode.BULK == persistedTransaction.getDebitMode() && Objects.nonNull(persistedTransaction.getBatchId())) {
							var request = SerializationUtils.clone(tranRequest);
							request.setExtendedType(ExtendedTypeDto.BULK_DISBURSEMENT);
							return bankClient.postTransaction(request);
						}
					}

				} else if (ExtendedTypeDto.BANK_TO_WALLET == tranRequest.getExtendedType()) {
					return processBankToWallet(tranRequest, persistedTransOptional);
				} else if (ExtendedTypeDto.WALLET_TO_BANK == tranRequest.getExtendedType()) {
					return processWalletToBank(tranRequest, persistedTransOptional);
				}
			}
			case UTILITY -> {
				return utilityAggregatorClient.postTransaction(tranRequest);
			}
		}

		return bankClient.postTransaction(tranRequest);
	}

	private TransactionDto processBankToWallet(TransactionDto transactionDto,
	                                           Optional<Transaction> persistedTranOptional) {

		if (persistedTranOptional.isEmpty()) {
			TransactionUtil.setResponse(transactionDto, "004", "Invalid transaction");
			return transactionDto;
		}

		var persistedTransaction = persistedTranOptional.get();
		try {

			if (DebitMode.BULK == persistedTransaction.getDebitMode() && Objects.nonNull(persistedTransaction.getBatchId())) {
				//this only applies to bulk payments for now
				persistedTransaction.setDebitResponseCode("000");
				persistedTransaction.setDebitResponseDescription("Bulk debit approved or completed successfully");
			} else {
				//process 1st leg as individual payment - bank debit
				TransactionDto debitResponse;

				try {
					var debitRequest = SerializationUtils.clone(transactionDto);
					debitRequest.setDestinationAccount(null);
					debitResponse = bankClient.postTransaction(debitRequest);
				} catch (Exception e) {
					log.error("Error processing Bank To Wallet", e);
					transactionDto.setResponseCode("006");
					transactionDto.setResponseDescription("Error processing request");
					return transactionDto;
				}

				persistedTransaction.setDebitResponseCode(debitResponse.getResponseCode());
				persistedTransaction.setDebitResponseDescription(debitResponse.getResponseDescription());
				persistedTransaction.setDebitReference(debitResponse.getUpstreamReference());

				if (!isSuccessful(debitResponse)) {
					return debitResponse;
				}
			}

			//process wallet credit - 2nd leg
			var creditRequest = SerializationUtils.clone(transactionDto);
			creditRequest.getAdditionalData().clear();

			// Add IMTT waiver reason if applicable
			if (StringUtils.hasText(persistedTransaction.getImttWaiverReason())) {
				creditRequest.getAdditionalData().put(IMTT_WAIVER_REASON, persistedTransaction.getImttWaiverReason().trim());
			}

			// Add sender name (participant name) for reporting/support
			participantService.get(persistedTransaction.getClientId())
				.ifPresent(participant -> creditRequest.getAdditionalData().put(SENDER_FULL_NAME, participant.getName()));

			creditRequest.setTransactionType(TransactionTypeDto.DEPOSIT);
			creditRequest.setSourceAccount(serviceConfig.getBankToWalletSuspense());
			var creditResponse = walletClient.postTransaction(creditRequest);

			persistedTransaction.setCreditResponseCode(creditResponse.getResponseCode());
			persistedTransaction.setCreditResponseDescription(creditResponse.getResponseDescription());
			persistedTransaction.setCreditReference(creditResponse.getUpstreamReference());
			return creditResponse;

		} catch (Exception e) {
			log.error("Error processing Bank To Wallet", e);
			transactionDto.setResponseCode("006");
			transactionDto.setResponseDescription("Error processing request");
		} finally {
			put(persistedTransaction);
		}

		return transactionDto;
	}

	private TransactionDto processWalletToBank(TransactionDto transactionDto,
	                                           Optional<Transaction> persistedTranOptional) {

		if (persistedTranOptional.isEmpty()) {
			TransactionUtil.setResponse(transactionDto, "004", "Invalid transaction");
			return transactionDto;
		}

		var persistedTransaction = persistedTranOptional.get();

		try {

			TransactionDto debitResponse;

			//process wallet debit - 1st leg
			try {
				var debitRequest = SerializationUtils.clone(transactionDto);
				debitRequest.setTransactionType(TransactionTypeDto.WITHDRAWAL);
				debitRequest.setParticipantId(serviceConfig.getWalletToBankParticipantId());
				debitResponse = walletClient.postTransaction(debitRequest);
			} catch (Exception e) {
				log.error("Error processing Wallet To Bank", e);
				transactionDto.setResponseCode("006");
				transactionDto.setResponseDescription("Error processing request");
				return transactionDto;
			}

			persistedTransaction.setDebitResponseCode(debitResponse.getResponseCode());
			persistedTransaction.setDebitResponseDescription(debitResponse.getResponseDescription());
			persistedTransaction.setDebitReference(debitResponse.getUpstreamReference());

			if (!isSuccessful(debitResponse)) {
				return debitResponse;
			}

			//process bank credit - 2nd leg
			var creditRequest = SerializationUtils.clone(transactionDto);
			creditRequest.setSourceAccount(null);
			creditRequest.getAdditionalData().clear();
			var creditResponse = bankClient.postTransaction(creditRequest);

			persistedTransaction.setCreditResponseCode(creditResponse.getResponseCode());
			persistedTransaction.setCreditResponseDescription(creditResponse.getResponseDescription());
			persistedTransaction.setCreditReference(creditResponse.getUpstreamReference());
			return creditResponse; //todo maybe credit failure should trigger a reversal

		} catch (Exception e) {
			log.error("Error processing Wallet To Bank", e);
			transactionDto.setResponseCode("006");
			transactionDto.setResponseDescription("Error processing request");
		} finally {
			put(persistedTransaction);
		}

		return transactionDto;
	}

	@Override
	@Transactional(readOnly = true)
	public Page<Transaction> getClientTransactions(String clientId, Pageable pageable) {

		return repository.findAllByClientIdAndBatchIdIsNull(clientId, pageable);
	}

	@Override
	@Transactional(readOnly = true)
	public Page<Transaction> searchClientTransactions(String clientId, String search, Pageable pageable) {
		search = search.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
		return repository.searchClientTransactions(clientId, search, pageable);
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<Transaction> getClientTransaction(String clientId, String transactionId) {

		return repository.findFirstByIdAndClientId(transactionId, clientId);
	}

	@Override
	public Transaction processApprovedTransaction(Transaction transaction) {

		// TELEGRAPHIC never reaches core banking from here — the wire is executed manually
		// by International Banking after their own review. Client approval hands the
		// request to the back-office review queue and stops.
		if (TELEGRAPHIC == transaction.getExtendedType()) {
			transaction.setStatus(AUTH_APPROVED);
			transaction.setProcessed(LocalDateTime.now());
			transaction.setReference(getReference(transaction));
			transaction.setResponseCode("003");
			transaction.setResponseDescription("Request approved and submitted for processing");
			put(transaction);

			var participantName = participantService.get(transaction.getClientId())
					.map(participant -> participant.getName())
					.orElse(transaction.getSourceAccountName());
			reviewService.openReview(ReviewResourceType.TELEGRAPHIC_TRANSFER, transaction.getId(),
					transaction.getClientId(), participantName, transaction.getReference());

			notifyBackOfficeTtRequest(transaction, participantName);
			return transaction;
		}

		try {
			var tranRequest = TransactionDto.builder()
					.currency(transaction.getCurrency())
					.amount(TransactionUtil.getAmountInMinorCurrency(transaction.getAmount()))
					.sourceAccount(transaction.getSourceAccount())
					.sourceAccountBranch(transaction.getSourceAccountBranch())
					.destinationAccount(transaction.getBeneficiaryAccount())
					.messageType(MessageType.REQUEST)
					.paymentType(PaymentTypeDto.ACCOUNT)
					.reference(getReference(transaction))
					.narration(transaction.getNarration())
					.transactionType(TransactionTypeDto.valueOf(transaction.getType().name()))
					.extendedType(ExtendedTypeDto.valueOf(transaction.getExtendedType().name()))
					.additionalData(new HashMap<>())
					.build();

			if (DebitMode.BULK == transaction.getDebitMode() && Objects.nonNull(transaction.getBatchId())) {
				tranRequest.setReference(transaction.getDebitReference());
			}

			if (transaction.isImttWaived()) {
				tranRequest.getAdditionalData().put(IMTT_WAIVED, "TRUE");
				if (StringUtils.hasText(transaction.getImttWaiverReason())) {
					tranRequest.getAdditionalData().put(IMTT_WAIVER_REASON, transaction.getImttWaiverReason().trim());
				}
			}

			if (transaction.isBeneficiaryDetailsOnStatement()) {
				tranRequest.setNarration(String.format("%s - %s", transaction.getNarration(), transaction.getBeneficiaryName()));
			}

			if (TranType.UTILITY == transaction.getType()) {
				tranRequest.setMsisdn(transaction.getBeneficiaryAccount());
				tranRequest.setDestinationAccount(transaction.getBeneficiaryAccount());
				tranRequest.setProvider(transaction.getProvider());
				tranRequest.setProviderProduct(transaction.getProviderProduct());
				tranRequest.setPreApproved(false);
			}

			var tranResponse = processRequest(tranRequest, Optional.of(transaction));

			transaction.setStatus(TranStatus.COMPLETED);
			transaction.setProcessed(LocalDateTime.now());
			transaction.setReference(tranRequest.getReference());
			transaction.setUpstreamReference(tranResponse.getUpstreamReference());
			transaction.setResponseCode(tranResponse.getResponseCode());
			transaction.setResponseDescription(tranResponse.getResponseDescription());

			if (isSuccessful(tranResponse)) {

				if (RTGS == transaction.getExtendedType() && serviceConfig.isRtgsNotificationsEnabled()) {
					transaction.setNotificationStatus(NotificationStatus.PENDING);
				} else {
					transaction.setNotificationStatus(NotificationStatus.NOT_REQUIRED);
				}

				//only notify non batch transactions — isolated so notification
				//failures never affect the transaction status
				if (!StringUtils.hasText(transaction.getBatchId())) {
					try {
						var subject = String.format(
								"Online Banking Payment Confirmation - Reference: %s | %s",
								tranResponse.getReference(), WebUtil.getParticipantName());
						var attachmentName = String.format("Payment-Confirmation-%s.pdf", LocalDateTime.now());
						var attachmentData = fileExportService.generateTransactionConfirmation(transaction);
						var notificationContent = getTranEmailNotification(transaction.getInitiatorName());

						// Send confirmation to initiator (TO) and CC all approvers who participated
						var initiator = userService.get(transaction.getInitiatedBy());
						var toEmail = initiator.map(User::getEmail)
								.orElse(Objects.requireNonNull(WebUtil.getCurrentUser()).getEmail());

						// Collect approver emails from queued action events (verifiers + final approver)
						var ccEmails = new java.util.LinkedHashSet<String>();
						ccEmails.add(Objects.requireNonNull(WebUtil.getCurrentUser()).getEmail());
						actionService.getActionByResource(transaction.getId(), transaction.getClientId())
								.ifPresent(action -> action.getActionEvents().forEach(event ->
										userService.get(event.getCreatedBy())
												.ifPresent(approver -> ccEmails.add(approver.getEmail()))));
						ccEmails.remove(toEmail);

						notificationService.sendEmail(new String[]{toEmail},
								ccEmails.toArray(new String[0]), new String[]{},
								subject, notificationContent, attachmentData, attachmentName);
					} catch (Exception e) {
						log.error("Failed to send payment confirmation for transaction {}", transaction.getId(), e);
					}
				}
			}

		} catch (Exception e) {
			log.error("Error occurred processing request", e);
			transaction.setStatus(TranStatus.ERROR);
			transaction.setResponseCode("96");
			transaction.setResponseDescription("Unexpected error occurred processing request");
		} finally {
			transaction.setProcessed(LocalDateTime.now());
			put(transaction);
		}

		return transaction;
	}

	/**
	 * Resolves source account name from participant.
	 * Returns null for BACK_OFFICE participants (they provide it via batch upload).
	 */
	private String resolveSourceAccountName(String clientId) {
		return participantService.get(clientId)
				.filter(p -> p.getParticipantType() != ParticipantType.BACK_OFFICE)
				.map(zw.co.innbucks.online.banking.domain.model.Participant::getName)
				.orElse(null);
	}

	@Override
	@Transactional(readOnly = true)
	public long countPendingByBeneficiary(String clientId, String beneficiaryId) {
		return repository.countPendingByBeneficiary(clientId, beneficiaryId);
	}

	@Override
	public JpaCrudRepository<Transaction> getRepository() {

		return repository;
	}
}
