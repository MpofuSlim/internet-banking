package zw.co.innbucks.online.banking.service.impl;

import java.math.BigDecimal;

import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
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
import zw.co.innbucks.core.model.BankTranType;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.core.rest.client.BankersRealmClient;
import zw.co.innbucks.core.rest.client.UtilityAggregatorClient;
import zw.co.innbucks.core.rest.client.VeenguClient;
import zw.co.innbucks.core.rest.client.ZimSwitchClient;
import zw.co.innbucks.core.util.TransactionUtil;
import zw.co.innbucks.core.util.Util;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.audit.RefundAudit;
import zw.co.innbucks.online.banking.config.NeverLeftProof;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.RecipientList;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.dto.AccountInquiryResponseDto;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.BatchTransactionSummary;
import zw.co.innbucks.online.banking.domain.dto.HeldWalletTransferDto;
import zw.co.innbucks.online.banking.domain.dto.OnlineBankingActivity;
import zw.co.innbucks.online.banking.domain.dto.RtgsCsvLine;
import zw.co.innbucks.online.banking.domain.dto.TransactionSummary;
import zw.co.innbucks.online.banking.domain.dto.TransferCsvLive;
import zw.co.innbucks.online.banking.domain.enums.BeneficiaryStatus;
import zw.co.innbucks.online.banking.domain.model.Beneficiary;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.AmountBasis;
import zw.co.innbucks.online.banking.domain.enums.BeneficiaryType;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeTransactionKind;
import zw.co.innbucks.online.banking.domain.enums.BatchEntryValidationMode;
import zw.co.innbucks.online.banking.domain.enums.BatchType;
import zw.co.innbucks.online.banking.domain.enums.DebitMode;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.NotificationStatus;
import zw.co.innbucks.online.banking.domain.enums.OwnerType;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.enums.PaymentBasis;
import zw.co.innbucks.online.banking.domain.enums.ReviewResourceType;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.util.AccountNumbers;
import zw.co.innbucks.online.banking.util.HeldWalletState;
import zw.co.innbucks.online.banking.util.MsisdnUtil;
import zw.co.innbucks.online.banking.domain.model.Batch;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.QueuedActionEvent;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.domain.model.TelegraphicTransferRequest;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.repository.TransactionRepository;
import zw.co.innbucks.online.banking.repository.TelegraphicTransferRequestRepository;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AttachmentService;
import zw.co.innbucks.online.banking.service.AuthProfileService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.BackOfficeReviewService;
import zw.co.innbucks.online.banking.service.ReferenceSequenceService;
import zw.co.innbucks.online.banking.service.SafTransactionService;
import zw.co.innbucks.online.banking.service.BatchService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.FileExportService;
import zw.co.innbucks.online.banking.service.BeneficiaryService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.util.BulkEntryRefund;
import zw.co.innbucks.online.banking.util.ResponseCodes;
import zw.co.innbucks.online.banking.util.SingleLegOutcome;
import zw.co.innbucks.online.banking.util.UtilityPaymentOutcome;
import zw.co.innbucks.online.banking.util.UtilityPaymentVerdict;
import zw.co.innbucks.online.banking.util.WalletLegOutcome;
import zw.co.innbucks.online.banking.util.WalletLegVerdict;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import static zw.co.innbucks.core.util.AdditionalDataTags.IMTT_WAIVED;
import static zw.co.innbucks.core.util.AdditionalDataTags.IMTT_WAIVER_REASON;
import static zw.co.innbucks.core.util.AdditionalDataTags.RECEIVER_BANK_NAME;
import static zw.co.innbucks.core.util.AdditionalDataTags.SENDER_FIRSTNAME;
import static zw.co.innbucks.core.util.AdditionalDataTags.SENDER_LASTNAME;
import static zw.co.innbucks.core.util.AdditionalDataTags.SENDER_FULL_NAME;
import static zw.co.innbucks.core.util.TransactionUtil.isSuccessful;
import static zw.co.innbucks.core.util.TransactionUtil.isWalletAccount;
import static zw.co.innbucks.core.util.TransactionUtil.isWalletTransaction;
import static zw.co.innbucks.core.util.Util.getFormattedMsisdn;
import static zw.co.innbucks.core.util.Util.isMsisdn;
import static zw.co.innbucks.online.banking.domain.enums.ExtendedType.INTERNAL;
import static zw.co.innbucks.online.banking.domain.enums.ExtendedType.RTGS;
import static zw.co.innbucks.online.banking.domain.enums.ExtendedType.TELEGRAPHIC;
import static zw.co.innbucks.online.banking.domain.enums.ExtendedType.ZIPIT;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.ROLE_CLIENT;
import static zw.co.innbucks.online.banking.domain.enums.TranStatus.AUTH_APPROVED;
import static zw.co.innbucks.online.banking.domain.enums.TranStatus.BULK_DEBIT_APPROVED;
import static zw.co.innbucks.online.banking.domain.enums.TranStatus.BULK_DEBIT_FAILED;
import static zw.co.innbucks.online.banking.domain.enums.TranStatus.ERROR;
import static zw.co.innbucks.online.banking.domain.enums.TranStatus.PENDING_BULK_DEBIT;
import static zw.co.innbucks.online.banking.domain.enums.TranStatus.REJECTED;
import static zw.co.innbucks.online.banking.util.ServiceUtils.debitReversal;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getReference;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getTranApprovalRequiredEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getTranEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getTranRejectedEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getTelegraphicTransferRequestSubmittedEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.mapTransferType;

@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class TransactionServiceImpl extends AbstractJpaCrudService<Transaction> implements TransactionService {

	// Once a ZIPIT is past its escalation window, warn on every Nth enquiry rather than every one. Enquiries
	// are gated by the reconciliation grace window (2 min by default), so this is roughly hourly.
	private static final int ESCALATION_LOG_EVERY_N_ATTEMPTS = 30;

	// A basket's children may REUSE the one bulk-debit reference only when NO leg is deduplicated by a
	// downstream on the reference we send. INTERNAL stays inside the BR ledger (children separated by
	// destination account). BANK_TO_WALLET / WALLET_TO_BANK stay inside InnBucks and cross only into Veengu,
	// whose sole reference-based dedup (VeenguServiceImpl.processDeposit) is gated by the participant's
	// validateDuplicates flag — OFF for our wallet participants — so a shared reference credits every child
	// and lets recon tie all of them to the single debit by reference. ⚠️ LOAD-BEARING PRECONDITION: if
	// validateDuplicates is ever turned ON for a wallet participant, remove the two wallet types from this
	// set, or every bulk wallet batch will pay only its FIRST entry (children 2..n rejected as "94 Duplicate
	// request"). RTGS and ZIPIT are deliberately absent: other banks / zimswitch dedup UNCONDITIONALLY, so
	// each of their children must carry its own reference (see the bulk-child reference tests).
	private static final Set<ExtendedType> BULK_SHARED_REFERENCE_TYPES =
			EnumSet.of(ExtendedType.INTERNAL, ExtendedType.BANK_TO_WALLET, ExtendedType.WALLET_TO_BANK);

	protected final BankersRealmClient    bankClient;
	protected final TransactionRepository repository;
	protected final UserService           userService;
	protected final VeenguClient          walletClient;
	protected final ZimSwitchClient       zimSwitchClient;
	protected final ServiceConfig         serviceConfig;
	protected final ActionService         actionService;
	protected final ClientAccountService  accountService;
	protected final FileExportService     fileExportService;
	protected final ParticipantService    participantService;
	protected final ClientFeatureService  clientFeatureService;
	protected final NotificationService   notificationService;
	protected final AuthorizationService      authorizationService;
	protected final BeneficiaryService        beneficiaryService;
	protected final UtilityAggregatorClient   utilityAggregatorClient;
	protected final SystemSettingService      systemSettingService;
	protected final TelegraphicTransferRequestRepository       telegraphicTransferRequestRepository;
	protected final AttachmentService         attachmentService;
	protected final BackOfficeReviewService   reviewService;
	protected final ReferenceSequenceService  referenceSequenceService;
	protected final ApprovalDelegator         approvalDelegator;
	protected final TransactionTemplate       transactionTemplate;
	protected final AuditEventPublisher       auditEventPublisher;
	protected final SafTransactionService     safTransactionService;
	protected final AuthProfileService        authProfileService;
	protected final NeverLeftProof            neverLeftProof;

	private static final String AUDIT_RESOURCE_TYPE = "Transaction";

	/** Core banking's "the money moved". Any other code on a COMPLETED transaction is a decline. */
	private static final String SUCCESS_RESPONSE_CODE = "000";

	/**
	 * What a customer is told when a transfer failed and the upstream gave no reason of its own. One string
	 * for every rail: a failure is a failure, and which of our services could not reach which other one is
	 * our plumbing, not something to narrate on the customer's screen. Where an upstream DOES give a reason
	 * ("Invalid account at POSB"), that always wins — it is the only thing that tells them what to fix.
	 */
	private static final String TRANSFER_FAILED_DESCRIPTION = "Unexpected error occurred processing request";
	// What a held wallet leg reads as when no answer exists at all (our own read timeout): the wallet
	// platform's own "still being processed" code and wording, so a lost reply and an explicit "in
	// progress" read identically — they are the same situation.
	private static final String WALLET_IN_PROGRESS_CODE = "009";
	private static final String WALLET_IN_PROGRESS_DESCRIPTION = "Request is still being processed";
	// A settled held line's wording when the verdict came without one of its own.
	private static final String WALLET_LEG_PAID_DESCRIPTION = "Approved or completed successfully";
	// A hand settle that finds the line already settled — by the enquiry, or by another officer.
	private static final String NO_LONGER_HELD = "This transfer is no longer awaiting an outcome";
	// A hand settle whose payment moved to another question between the officer's look and the write.
	private static final String CHANGED_SINCE_CHECKED = "This payment has changed since you opened it. Reload and check it again.";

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

		// The bank's own tax payment is withdrawn under the authority it was captured under. This method
		// has no other permission check, and the generic back-office cancel URL answers to the transfer
		// permission every teller holds, so without this a teller could cancel finance's payment.
		if (isBankTaxPayment(transaction) && !holdsBankTaxInitiate()) {
			auditEventPublisher.publishDenied(AuditAction.TRANSACTION_CANCELLED, BANK_TAX_FORBIDDEN,
					bankTaxDetails(transaction));
			throw new ValidationException(BANK_TAX_FORBIDDEN);
		}

		//check if status is valid to be canceled. PARTIALLY_APPROVED is cancellable — partial
		//approvals park the transaction there (TIERED/EXTENDED), and the initiator must still be
		//able to withdraw it mid-approval (cancelBatch allows the same).
		if (TranStatus.INITIATED != transaction.getStatus() && TranStatus.PENDING != transaction.getStatus()
				&& TranStatus.PARTIALLY_APPROVED != transaction.getStatus()) {
			throw new ValidationException("The transaction is no longer eligible for cancellation");
		}

		transaction.setResponseCode(ResponseCodes.REJECTED);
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

		var cancelled = put(transaction);

		var event = AuditEvent.builder()
				.action(AuditAction.TRANSACTION_CANCELLED)
				.result(AuditResult.SUCCESS)
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(transactionId)
				.build();
		event.with("amount", transaction.getAmount());
		event.with("currency", transaction.getCurrency());
		auditEventPublisher.publish(event);

		return cancelled;
	}

	/**
	 * The money details worth keeping on a transaction record. Beneficiary account is masked by the
	 * sanitizer on the way in — the audit trail identifies an account, it does not reproduce it.
	 */
	private Map<String, Object> transactionDetails(Transaction transaction) {

		Map<String, Object> details = new HashMap<>();
		details.put("amount", transaction.getAmount());
		details.put("currency", transaction.getCurrency());
		details.put("type", transaction.getType());
		details.put("extendedType", transaction.getExtendedType());
		details.put("sourceAccount", transaction.getSourceAccount());
		details.put("beneficiaryAccount", transaction.getBeneficiaryAccount());
		details.put("beneficiaryName", transaction.getBeneficiaryName());
		details.put("batchId", transaction.getBatchId());
		return details;
	}

	/**
	 * Records where a dispatched transaction came to rest. Called from the one place every dispatch
	 * lands (the finally block of the core-banking call) and from the ZIPIT reconciliation settle, so
	 * a transfer is recorded exactly once however it finished.
	 *
	 * PROCESSING is deliberately NOT recorded as an outcome — it is not one. A ZIPIT parked awaiting
	 * settlement gets its COMPLETED/FAILED record later, from the reconciliation path.
	 */
	private void recordTransactionOutcome(Transaction transaction) {

		if (TranStatus.COMPLETED != transaction.getStatus() && TranStatus.ERROR != transaction.getStatus()) {
			return;
		}

		// COMPLETED IS "FINISHED", NOT "WORKED". processApprovedTransaction sets COMPLETED on every
		// non-ZIPIT dispatch that did not throw — including one the bank DECLINED. What separates a
		// payment that moved money from one that did not is the response code, which is why the very
		// next thing that method does is ask isSuccessful() before sending a confirmation, and why the
		// UI paints COMPLETED-with-a-bad-code as a red "TRAN FAILED".
		//
		// Read the status alone and the audit trail calls a declined payment a successful one — the
		// single question this trail exists to answer, answered wrongly, and invisibly: a search for
		// FAILUREs would come back clean.
		//
		// Same rule StandingOrderServiceImpl applies to a processed payment, and the same one the UI
		// paints with. (TransactionUtil.isSuccessful takes a response, not a persisted transaction.)
		boolean succeeded = TranStatus.COMPLETED == transaction.getStatus()
				&& SUCCESS_RESPONSE_CODE.equalsIgnoreCase(transaction.getResponseCode());

		var event = AuditEvent.builder()
				.action(succeeded ? AuditAction.TRANSACTION_COMPLETED : AuditAction.TRANSACTION_FAILED)
				.result(succeeded ? AuditResult.SUCCESS : AuditResult.FAILURE)
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(transaction.getId())
				.failureReason(succeeded ? null : transaction.getResponseDescription())
				.details(transactionDetails(transaction))
				.build();
		event.with("responseCode", transaction.getResponseCode());
		event.with("reference", transaction.getReference());
		auditEventPublisher.publish(event);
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
			// NOT "096": that is zimswitch's code for an AMBIGUOUS outcome (may have moved money, keep
			// polling), and stamping it on a child we know definitively failed gave one string two opposite
			// meanings — and put it in front of recon, who cannot then tell "we don't know" from "it failed".
			repository.failBulkDebitBatchTransactions(batch.getId(), ResponseCodes.TRAN_PROCESSING_ERROR,
					"Unexpected error occurred processing bulk debit");
		} else if (REJECTED == batch.getStatus()) {
			repository.rejectBatchTransactions(batch.getId(), batch.getRejectedBy(), batch.getRejectedReason());
		}
	}

	@Override
	public void updateTransactionAsync(Transaction snapshot, TranStatus expectedCurrentStatus) {

		// Lock, then compare, then overlay — all in this one transaction. The lock makes a concurrent
		// bulk UPDATE (claim, cancel, approval sync) wait for the save rather than land between the
		// check and the write. put() re-reads the row inside the same persistence context, so it
		// overlays onto the locked instance.
		var current = repository.lockById(snapshot.getId());

		if (current.isEmpty()) {
			log.error("Dropping queued save of transaction {}: row no longer exists", snapshot.getId());
			return;
		}

		if (current.get().getStatus() != expectedCurrentStatus) {
			// The row moved on while this save sat in the queue. Its newer state wins; writing the
			// snapshot would regress it (the stuck-batch incident: PROCESSING written back over a
			// completed, bank-answered child). WARN, not ERROR: under a queue backlog the verification
			// poller legitimately re-verifies a row before its first save lands, and every duplicate
			// is correctly dropped here — noise, not a fault. The line still names both states so a
			// genuine regression attempt is recognisable.
			log.warn("Dropping queued save of transaction {} (batch {}): row is {} but the caller last saw {}; "
							+ "snapshot wanted {} / {}",
					snapshot.getId(), snapshot.getBatchId(), current.get().getStatus(), expectedCurrentStatus,
					snapshot.getStatus(), snapshot.getResponseCode());
			return;
		}

		put(snapshot);
	}

	@Override
	public int settleAnsweredProcessingChildren(String batchId) {
		return repository.settleAnsweredProcessingChildren(batchId);
	}

	@Override
	public int syncInitiatedChildrenToPendingBulkDebit(String batchId, List<String> approvedBy) {

		// Reuses the INITIATED-guarded approve UPDATE to advance stranded children to PENDING_BULK_DEBIT.
		return repository.approveBatchTransactions(batchId, approvedBy, PENDING_BULK_DEBIT);
	}

	static final String BANK_TAX_FORBIDDEN       = "You do not have permission to pay the bank's ZIMRA tax";
	static final String BACK_OFFICE_PAYMENT_ONLY = "This payment type is not available from the back office";

	/**
	 * The bank paying its OWN ZIMRA domestic tax: a domestic-tax payment owned by the back-office
	 * participant. Decided from the row and its owner, never from the endpoint it arrived on, so the same
	 * answer holds at capture, cancel, list and detail. JPQL twin: TransactionRepository.BANK_TAX_PAYMENT
	 * (which is only ever run against the back-office participant's rows).
	 */
	private boolean isBankTaxPayment(Transaction transaction,
	                                 zw.co.innbucks.online.banking.domain.model.Participant participant) {

		return participant != null
				&& ParticipantType.BACK_OFFICE == participant.getParticipantType()
				&& ClientFeature.ZIMRA_DOMESTIC_TAX == featureGate(transaction);
	}

	@Override
	public boolean isBankTaxPayment(Transaction transaction) {

		// The cheap half first: almost every caller holds an ordinary transfer, and must not pay for a
		// participant read to learn that.
		if (transaction == null || ClientFeature.ZIMRA_DOMESTIC_TAX != featureGate(transaction)) {
			return false;
		}
		return isBankTaxPayment(transaction, participantService.get(transaction.getClientId()).orElse(null));
	}

	@Override
	public BackOfficeTransactionKind backOfficeKindOf(Transaction transaction) {

		return isBankTaxPayment(transaction) ? BackOfficeTransactionKind.BANK_TAX : BackOfficeTransactionKind.TRANSFER;
	}

	private static boolean holdsBankTaxInitiate() {

		return WebUtil.hasPermission(String.valueOf(SystemPermission.ZIMRA_TAX_PAY_INITIATE))
				|| WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_ADMIN));
	}

	private Map<String, Object> bankTaxDetails(Transaction transaction) {

		var details = transactionDetails(transaction);
		details.put("bankTaxPayment", true);
		return details;
	}

	/**
	 * What the back-office participant may NOT own, and who may capture what it may. Returns the refusal,
	 * or null to carry on.
	 *
	 * <p>A payment (airtime, customs, any utility) owned by the bank itself has no screen, no owner and no
	 * account control: only its own domestic tax is allowed. And that one answers to the bank-tax capture
	 * permission HERE, in the service: the generic back-office initiate URL is open to every transfer
	 * holder, so the URL rule in front of the bank-tax endpoint cannot be the only gate.
	 */
	private ActionResponseDto bankOwnedPaymentRefusal(Transaction transaction,
	                                                  zw.co.innbucks.online.banking.domain.model.Participant participant,
	                                                  boolean bankTax) {

		if (ParticipantType.BACK_OFFICE != participant.getParticipantType()) {
			return null;
		}
		var payment = TranType.UTILITY == transaction.getType() || ExtendedType.PAYMENT == transaction.getExtendedType();
		if (!payment) {
			return null;
		}

		String refusal = null;
		String code = ResponseCodes.INVALID_REQUEST;
		// Both halves must say "payment": a domestic-tax body typed as a TRANSFER would skip the utility
		// enrichment and be dispatched down the transfer rail.
		if (!bankTax || TranType.UTILITY != transaction.getType()) {
			refusal = BACK_OFFICE_PAYMENT_ONLY;
		} else if (!holdsBankTaxInitiate()) {
			refusal = BANK_TAX_FORBIDDEN;
			code = ResponseCodes.FORBIDDEN;
		}
		if (refusal == null) {
			return null;
		}

		log.warn("Back office payment refused for clientId: {}, requestedBy: {}: {}",
				transaction.getClientId(), WebUtil.getUserFullName(), refusal);
		auditEventPublisher.publishDenied(AuditAction.TRANSACTION_INITIATED, refusal, transactionDetails(transaction));
		return ActionResponseDto.builder().responseCode(code).responseDescription(refusal).build();
	}

	/**
	 * The feature a transfer type sits behind, or null when it is always available. Only the types
	 * business can withdraw from a client type are listed — the everyday transfer rails are not gateable.
	 */
	private ClientFeature featureGate(Transaction transaction) {

		if (transaction == null || transaction.getExtendedType() == null) {
			return null;
		}

		return switch (transaction.getExtendedType()) {
			case TELEGRAPHIC -> ClientFeature.TELEGRAPHIC_TRANSFER;
			case ZIPIT -> ClientFeature.ZIPIT;
			case RTGS -> ClientFeature.RTGS;
			case INTERNAL -> ClientFeature.INTERNAL_TRANSFER;
			case OWN_ACCOUNT -> ClientFeature.OWN_ACCOUNT_TRANSFER;
			// Both wallet directions share one kill switch; a wallet-resolved transfer has no own view page.
			case WALLET_TO_BANK, BANK_TO_WALLET -> ClientFeature.WALLET_TRANSFER;
			// A PAYMENT is airtime or ZIMRA, split by provider (mobile-network/unresolved = airtime; any
			// other named provider = ZIMRA), then ZIMRA splits again by product. The provider fork mirrors
			// enrichUtilityTransaction and lives in isUtilityProvider so the two cannot drift.
			case PAYMENT -> !isUtilityProvider(transaction.getProvider())
					? ClientFeature.AIRTIME
					: zimraFeature(transaction.getProviderProduct());
		};
	}

	/** A named provider that is not a mobile network — a ZIMRA/utility payment, not airtime. */
	private static boolean isUtilityProvider(String provider) {

		return StringUtils.hasText(provider)
				&& !"Econet".equalsIgnoreCase(provider)
				&& !"NetOne".equalsIgnoreCase(provider);
	}

	/**
	 * The feature a ZIMRA payment sits behind. Domestic tax is corporate-only; customs is open to
	 * individuals too, so customs is the default for any product that is not explicitly domestic — a new
	 * ZIMRA/utility product must add its own gate here rather than inherit the corporate-only one silently.
	 */
	private static ClientFeature zimraFeature(String providerProduct) {

		return "DOMESTIC_TAX".equalsIgnoreCase(providerProduct)
				? ClientFeature.ZIMRA_DOMESTIC_TAX
				: ClientFeature.ZIMRA_CUSTOMS_DUTY;
	}

	@Override
	public ActionResponseDto initiate(Transaction transaction) {

		normalizeBeneficiaryAccount(transaction);

		var participantOptional = participantService.get(transaction.getClientId());

		if (participantOptional.isEmpty()) {
			log.warn("Failed to locate linked client with clientId: {}, requestedBy: {}",
					transaction.getClientId(), WebUtil.getUserFullName());
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Failed to locate linked client")
					.build();
		}

		var participant = participantOptional.get();
		var accountType = "";
		Currency sourceAccountCurrency = null;
		ClientAccount sourceAccount = null;

		// Server-side half of the client feature matrix. Hiding the nav is not security: every client
		// user holds the same ROLE_CLIENT authorities regardless of type, so a withdrawn feature must
		// also be refused here. EVERY transfer/payment rail now resolves to its own ClientFeature (see
		// featureGate) — the matrix is the per-client-type kill switch for any of them.
		var gatedFeature = featureGate(transaction);

		if (gatedFeature != null && !clientFeatureService.isEnabled(gatedFeature, participant)) {
			log.warn("{} blocked — not enabled for clientId: {}, requestedBy: {}",
					gatedFeature, transaction.getClientId(), WebUtil.getUserFullName());
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription(String.format("%s are not available on this profile",
							gatedFeature.getLabel()))
					.build();
		}

		var bankTax = isBankTaxPayment(transaction, participant);
		var bankOwnedRefusal = bankOwnedPaymentRefusal(transaction, participant, bankTax);
		if (bankOwnedRefusal != null) {
			return bankOwnedRefusal;
		}

		// Validate the source account: for clients, and for the bank's own tax. A bank tax payment is
		// sourced like a client's payment — one of the participant's LINKED accounts, picked by id, number
		// and currency taken from the row — and never from the hand-typed branch below, which validates
		// nothing.
		if (WebUtil.hasPermission(String.valueOf(ROLE_CLIENT)) || bankTax) {
			var accountOptional = accountService.getClientAccount(WebUtil.getParticipantId(),
					transaction.getSourceAccountId());

			if (accountOptional.isEmpty()) {
				log.warn("Failed to locate linked account with clientId: {} accountId: {}, requestedBy: {}",
						WebUtil.getParticipantId(), transaction.getSourceAccountId(), WebUtil.getUserFullName());
				return ActionResponseDto.builder()
						.responseCode(ResponseCodes.INVALID_REQUEST)
						.responseDescription("Failed to locate linked account")
						.build();
			}

			var account = accountOptional.get();

			if (account.isReadOnlyAccount()) {
				log.warn("Attempt to transact with read-only account blocked for clientId: {} accountNumber: {}, requestedBy: {}"
						, WebUtil.getParticipantId(), account.getAccountNumber(), WebUtil.getUserFullName());
				return ActionResponseDto.builder()
						.responseCode(ResponseCodes.INVALID_REQUEST)
						.responseDescription("Account is read-only and cannot be used for transactions")
						.build();
			}

			transaction.setSourceAccount(account.getAccountNumber());
			accountType = account.getAccountType();
			sourceAccountCurrency = account.getCurrency();
			sourceAccount = account;

			if ("WALLET".equalsIgnoreCase(accountType)) {
				transaction.setSourceMsisdn(account.getMobileNumber());
			}

			if (bankTax) {
				// A general-ledger account has no branch of its own: the one chosen when it was registered
				// travels with the posting (blank posts in head office). A customer account sends none.
				// Whatever the request body said is overwritten either way.
				transaction.setSourceAccountBranch(AccountNumbers.isGeneralLedger(account.getAccountNumber())
						&& StringUtils.hasText(account.getBranchId()) ? account.getBranchId().trim() : null);
				// The amount is in the account's currency; a body naming another one would have the
				// checker approve a figure in a currency the account does not hold.
				if (account.getCurrency() != null) {
					transaction.setCurrency(account.getCurrency());
				}
			}

		} else {
			transaction.setSourceAccount(transaction.getSourceAccountId());
		}

		// Domestic tax: a registered account, to the registered TIN, or nothing. The page's account list
		// is convenience; a direct POST is what this stops.
		var zimraRefusal = validateZimraDomesticTax(transaction, participant, sourceAccount);
		if (zimraRefusal != null) {
			return zimraRefusal;
		}

		// ZIPIT v1: gated by the rollout flag, and bank-account sources only. The wallet block
		// is a server-side belt (the UI also hides wallet sources) so a forged API request can't
		// route a wallet-sourced ZIPIT — that path stays available to other channels via
		// zimswitch-integration, but is NOT exposed here.
		validateZipitSource(transaction, accountType);

		validateTransaction(transaction, sourceAccountCurrency);
		validateBeneficiaryBank(transaction);

		if (TranType.TRANSFER == transaction.getType() && INTERNAL == transaction.getExtendedType()) {
			mapTransferType(transaction, accountType);
		}

		if (TranType.UTILITY == transaction.getType()) {
			enrichUtilityTransaction(transaction, participant);
		}

		// Set sourceAccountName for non-backoffice participants (backoffice sets it manually)
		if (participant.getParticipantType() != ParticipantType.BACK_OFFICE
				&& !StringUtils.hasText(transaction.getSourceAccountName())) {
			transaction.setSourceAccountName(participant.getName());
		}
		// A back-office transfer names its payer by hand; the bank's tax is paid by the bank, under the
		// name ZIMRA knows it by, or the receipt would show no payer at all.
		if (bankTax) {
			transaction.setSourceAccountName(StringUtils.hasText(participant.getTaxpayerName())
					? participant.getTaxpayerName() : participant.getName());
		}

		// TELEGRAPHIC: stage the TT form data + upload sessions before the persist below —
		// the reload branch replaces the instance, and neither field is column-mapped.
		var stagedTelegraphicTransferRequest = transaction.getTelegraphicTransferRequest();
		var stagedTtSessionIds = transaction.getAttachmentSessionIds();

		if (!StringUtils.hasText(transaction.getId())) {
			// Stamp the initiator's department so back office transaction lists and detail/cancel/
			// report guards can scope by department. Null for client initiators and back office
			// staff with no department.
			transaction.setGroupId(WebUtil.getGroupId());
			transaction = post(transaction);
		} else {
			// Re-initiating an existing (draft) transaction by id. Scope the lookup to the signed-in
			// client AND gate on status: an unscoped, ungated reload let an initiator POST the id of a
			// settled/terminal transaction (or another client's) and have it reset to INITIATED and
			// re-queued for a second money movement (replay / double-spend). Only a PENDING draft — the
			// state the mapper stamps on a not-yet-initiated transaction — may be re-initiated.
			var tranOptional = repository.findFirstByIdAndClientId(transaction.getId(), WebUtil.getParticipantId());

			if (tranOptional.isEmpty() || TranStatus.PENDING != tranOptional.get().getStatus()) {
				return ActionResponseDto.builder()
						.responseCode(ResponseCodes.INVALID_REQUEST)
						.responseDescription("Transaction cannot be re-initiated")
						.build();
			}

			transaction = tranOptional.get();
		}

		// TELEGRAPHIC: persist the one-to-one form data and bind the uploaded documents in
		// the SAME transaction as the persist above — a failure here (e.g. an expired or
		// policy-violating attachment session) rolls the whole initiation back. The
		// exists-guard keeps a re-initiation of an existing transaction from double-binding.
		if (TELEGRAPHIC == transaction.getExtendedType() && stagedTelegraphicTransferRequest != null
				&& telegraphicTransferRequestRepository.findFirstByTransactionId(transaction.getId()).isEmpty()) {
			stagedTelegraphicTransferRequest.setTransactionId(transaction.getId());
			applyPaymentBasis(stagedTelegraphicTransferRequest);
			telegraphicTransferRequestRepository.saveAndFlush(stagedTelegraphicTransferRequest);
			// Re-attach the now-persistent form data so downstream reads in this same request
			// (validation already ran; SIMPLE-auth processing + Email #1) see the TT details.
			transaction.setTelegraphicTransferRequest(stagedTelegraphicTransferRequest);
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
						.type(switch (transaction.getExtendedType()) {
								case RTGS -> BeneficiaryType.RTGS_TRANSFER;
								case ZIPIT -> BeneficiaryType.ZIPIT_TRANSFER;
								default -> BeneficiaryType.INTERNAL_TRANSFER;
							})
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

		// Decided from the row that is actually being queued (a re-initiated draft replaced the request's
		// instance above), and never by the caller: under its own action the engine answers to the
		// bank-tax permissions, so the transfer pair every teller holds reaches neither half of it.
		final var queuedAsBankTax = isBankTaxPayment(transaction, participant);

		//initiate action
		var queuedAction = QueuedAction.builder()
				.action(queuedAsBankTax ? Action.BANK_TAX_PAYMENT : Action.TRANSACTION)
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

			// Recorded once the action is queued, and BEFORE the SIMPLE-auth path dives straight into
			// approval + dispatch — otherwise a same-breath auto-approval would be audited as approved
			// and completed with no record of anyone ever having asked for it.
			auditEventPublisher.publishSuccess(AuditAction.TRANSACTION_INITIATED, AUDIT_RESOURCE_TYPE,
					transaction.getId(), queuedAsBankTax ? bankTaxDetails(transaction) : transactionDetails(transaction));

			if (AuthType.SIMPLE == participant.getAuthType()) {
				return authorizationService.initiateActionApproval(queuedAction);
			} else {
				transaction.setResponseCode(ResponseCodes.TRAN_PENDING_AUTHORIZATION);
				transaction.setResponseDescription("Request initiated and is now pending authorization");
				put(transaction);

				// Get approvers based on who initiated and send notification. For back office
				// transfers, scope the recipients to the initiator's department (plus department-less
				// cross-department staff) when segregation is on — otherwise every TRANSFER_APPROVE
				// holder is notified of work they cannot approve. Mirrors the gating in
				// AuthorizationServiceImpl.validateDepartmentSegregation so notify and approve agree.
				boolean isBackOfficeInitiated = !WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT));
				List<User> approvers;
				if (isBackOfficeInitiated) {
					// The people who can actually decide it: telling the transfer supervisors about a
					// tax payment only they cannot approve would send them to a refusal.
					var approvePermission = queuedAsBankTax
							? SystemPermission.ZIMRA_TAX_PAY_APPROVE : SystemPermission.TRANSFER_APPROVE;
					String initiatorGroupId = transaction.getGroupId();
					if (systemSettingService.isDepartmentSegregationEnabled() && initiatorGroupId != null) {
						approvers = userService.getClientUsersByPermissionAndGroup(
								WebUtil.getParticipantId(), approvePermission, initiatorGroupId);
					} else {
						approvers = userService.getClientUsersByPermission(
								WebUtil.getParticipantId(), approvePermission);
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
					.responseCode(ResponseCodes.INVALID_REQUEST)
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
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Failed to locate linked request")
					.build();
		}

		return authorizationService.initiateActionApproval(queuedActionOptional.get());
	}

	// NOT_SUPPORTED — claim/call/record: with no wrapping transaction, authorizeAction
	// (its own @Transactional via proxy) commits and releases the QueuedAction lock in
	// milliseconds instead of holding it through the core-banking HTTP call, and the
	// approved() hook's PROCESSING claim commits BEFORE the external dispatch. The cost
	// is that the approval event and the resource update are no longer one atomic unit —
	// a crash between them parks the resource for back-office reconciliation (deliberate:
	// better a parked row than a rolled-back record of money that actually moved).
	@Override
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public Transaction processApproval(ActionApprovalRequest request) {
		return approvalDelegator.process(request, new ApprovalFlowHooks());
	}

	/** Variance points for {@link ApprovalDelegator} — the flow order lives there. */
	private final class ApprovalFlowHooks implements ApprovalDelegator.Hooks<Transaction, Transaction> {

		// A batch-ENTRY approval carries both the parent batch id (resourceId) and the child
		// transaction id (resourceEntryId); the action then resolves to the parent batch.
		private boolean isBatchEntry(ActionApprovalRequest request) {
			return StringUtils.hasText(request.getResourceId())
					&& StringUtils.hasText(request.getResourceEntryId());
		}

		@Override
		public Optional<QueuedAction> resolveAction(ActionApprovalRequest request) {
			return approvalDelegator.resolveParticipantScopedAction(request);
		}

		@Override
		public Optional<Transaction> loadResource(QueuedAction action, ActionApprovalRequest request) {
			var isBatchTran = isBatchEntry(request);
			action.setResourceEntry(isBatchTran);
			return isBatchTran ?
					repository.findFirstByIdAndBatchIdAndClientId(request.getResourceEntryId(),
							action.getResourceId(), action.getClientId()) :
					repository.findFirstByIdAndClientId(action.getResourceId(), action.getClientId());
		}

		@Override
		public boolean isEligible(Transaction transaction) {
			return transaction.getStatus() == TranStatus.INITIATED
					|| transaction.getStatus() == TranStatus.PARTIALLY_APPROVED;
		}

		@Override
		public Transaction actionNotFound(ActionApprovalRequest request) {
			log.warn("Failed to locate linked action for resourceId: {} linked to clientId: {}, requestedBy: {}",
					request.getResourceId(), WebUtil.getParticipantId(), WebUtil.getUserFullName());
			return Transaction.builder()
					.responseCode(ResponseCodes.NOT_FOUND)
					.responseDescription("Failed to locate linked request")
					.build();
		}

		@Override
		public Transaction resourceNotFound(QueuedAction action) {
			log.warn("Failed to locate transaction with id: {} for clientId: {}, requestedBy: {}",
					action.getResourceId(), WebUtil.getParticipantId(), WebUtil.getUserFullName());
			return Transaction.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Failed to locate linked transaction")
					.build();
		}

		@Override
		public Transaction notEligible(Transaction transaction) {
			log.warn("Attempted approval on transaction {} in non-approvable status {}",
					transaction.getId(), transaction.getStatus());
			return Transaction.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Transaction is no longer eligible for approval")
					.build();
		}

		@Override
		public Transaction approved(Transaction transaction, ActionApprovalRequest request,
		                            ActionResponseDto authResponse) {
			transaction.setApprovedBy(WebUtil.prependCurrentUser(transaction.getApprovedBy()));
			// pass put()'s RETURN — outside a wrapping transaction put() merges a detached
			// instance, so the caller's copy carries a stale @Version after the save
			return processApprovedTransaction(put(transaction));
		}

		@Override
		public Transaction partiallyApproved(Transaction transaction, ActionResponseDto authResponse) {
			transaction.setApprovedBy(WebUtil.prependCurrentUser(transaction.getApprovedBy()));
			// Reflect the partial state on the resource itself — siblings (Beneficiary/StandingOrder/
			// ServiceRequest) already do this. Without it the transaction sat in INITIATED through
			// every partial approval, so status-based queries/jobs/UI badges misread it. Already an
			// approvable resting status (see isEligible above).
			transaction.setStatus(TranStatus.PARTIALLY_APPROVED);
			transaction.setResponseCode(authResponse.getResponseCode());
			// Viewer-neutral wording — this is stored and shown to EVERY viewer of the details
			// page, not just the approver who acted ("from another user" misleads the final
			// approver). Matches the ServiceRequest phrasing.
			transaction.setResponseDescription("Transaction partially approved and pending final authorization");
			put(transaction);
			return transaction;
		}

		@Override
		public Transaction rejected(Transaction transaction, ActionApprovalRequest request,
		                            ActionResponseDto authResponse) {
			transaction.setRejectedBy(WebUtil.prependCurrentUser(transaction.getRejectedBy()));
			transaction.setStatus(REJECTED);
			transaction.setRejectedReason(request.getMessage());
			transaction.setProcessed(LocalDateTime.now());
			transaction.setReference(getReference(transaction));
			transaction.setResponseCode(authResponse.getResponseCode());
			transaction.setResponseDescription(authResponse.getResponseDescription());
			put(transaction);

			var initiatorOptional = userService.get(transaction.getInitiatedBy());

			//batch-entry rejections stay quiet — the batch-level outcome notifies the initiator
			if (initiatorOptional.isPresent() && !isBatchEntry(request)) {
				var notificationContent = getTranRejectedEmailNotification(transaction);
				var subject = String.format("Your Transaction Has Been Rejected on Online Banking | %s [%s]",
						WebUtil.getParticipantName(), Util.getRandomText(5));
				notificationService.sendEmail(new String[]{initiatorOptional.get().getEmail()}, subject,
						notificationContent, true);
			}

			//existing contract: rejection echoes the auth response on a synthetic entity
			return unhandled(authResponse);
		}

		@Override
		public Transaction unhandled(ActionResponseDto authResponse) {
			return Transaction.builder()
					.responseCode(authResponse.getResponseCode())
					.responseDescription(authResponse.getResponseDescription())
					.build();
		}
	}

	private static final BigDecimal PAYMENT_MIN_AMOUNT = new BigDecimal("0.50");
	private static final BigDecimal PAYMENT_MAX_AMOUNT = new BigDecimal("500");

	/**
	 * Account identifiers never contain whitespace, but values pasted from emails and spreadsheets
	 * arrive with stray spaces — including invisible ones (NBSP, zero-width) — which the receiving
	 * bank only rejects AFTER the transfer is approved ("Invalid account at FBC" for a beneficiary
	 * account of " 4827…"). Strip them up front so the number the approver sees is the number the
	 * rails accept. The JSON boundary (JacksonConfig) already trims the edges of every incoming
	 * string; this belt also removes INTERIOR spacing (e.g. an IBAN pasted in display groups) and
	 * covers beneficiary-sourced values saved before the boundary sanitizer existed. The SHAPE of
	 * what is left is judged in validateTransaction, once the rail is known. The repair runs on
	 * PAYMENT references too (a ZIMRA assessment number, an airtime msisdn) although the shape check
	 * does not: none of those formats can end in ".0" or start with a text marker, so the repair is
	 * a no-op there — deliberate, so a pasted reference loses its stray spacing the same way.
	 */
	private void normalizeBeneficiaryAccount(Transaction transaction) {
		transaction.setBeneficiaryAccount(AccountNumbers.normalize(transaction.getBeneficiaryAccount()));
	}

	/**
	 * ZIPIT source guard: the source MUST be a bank account — wallet-sourced ZIPIT stays available to
	 * other channels via zimswitch-integration but is not exposed here. Server-side belt to the UI (which
	 * also hides wallet sources) so a forged API request cannot slip a wallet-sourced ZIPIT through.
	 * Whether ZIPIT is available at all is the ClientFeature.ZIPIT gate in initiate(), not this method.
	 * @SneakyThrows mirrors validateTransaction so the checked ValidationException surfaces without a throws.
	 */
	@SneakyThrows
	private void validateZipitSource(Transaction transaction, String accountType) {
		if (ZIPIT != transaction.getExtendedType()) {
			return;
		}
		if ("WALLET".equalsIgnoreCase(accountType)) {
			throw new ValidationException("ZIPIT transfers are available from bank accounts only");
		}
	}

	/**
	 * RTGS and ZIPIT name the receiving bank by its BIN, and only a bank on the list for that rail can
	 * be paid. The transfer screens offer nothing else, so this is the server-side belt for a request
	 * that did not come from them, or that names a bank no longer on the list. Without it such a
	 * payment was accepted and the customer debited with no bank behind it: the mapper simply found no
	 * SWIFT code, and an RTGS notification then went out naming no bank at all.
	 * @SneakyThrows mirrors validateTransaction so the checked ValidationException surfaces without a throws.
	 */
	@SneakyThrows
	private void validateBeneficiaryBank(Transaction transaction) {
		if (RTGS != transaction.getExtendedType() && ZIPIT != transaction.getExtendedType()) {
			return;
		}
		var rail = ZIPIT == transaction.getExtendedType() ? BankTranType.ZIPIT : BankTranType.RTGS;
		if (!StringUtils.hasText(transaction.getBeneficiaryBankId())) {
			throw new ValidationException("Beneficiary bank is required for " + rail + " transfers");
		}
		var banks = authProfileService.getBanksByTranType(Optional.of(rail));
		boolean onTheList = banks != null && banks.stream()
				.anyMatch(bank -> transaction.getBeneficiaryBankId().equalsIgnoreCase(bank.getBin()));
		if (!onTheList) {
			throw new ValidationException("Beneficiary bank is not available for " + rail + " transfers");
		}
	}

	@SneakyThrows
	private void validateTransaction(Transaction transaction, Currency sourceAccountCurrency) {
		if (transaction.getAmount() == null || transaction.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
			throw new ValidationException("Amount must be greater than 0");
		}

		// Every transfer rail (bank account, wallet msisdn, IBAN) takes a destination the user typed or
		// pasted; a spreadsheet-mangled one ("11992257670.00", "9.14E+12") used to pass straight to the
		// rails and bounce after the debit. Payments are excluded: their "account" is a provider
		// reference (a ZIMRA assessment number, an airtime msisdn) with its own format rules.
		if (TranType.TRANSFER == transaction.getType()) {
			var accountDefect = AccountNumbers.defect(transaction.getBeneficiaryAccount(), AccountNumbers.Source.FORM);
			if (accountDefect.isPresent()) {
				throw new ValidationException("Beneficiary account " + accountDefect.get());
			}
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
			validateTelegraphicTransfer(transaction, sourceAccountCurrency);
		}
	}

	// 8 or 11 characters: 6 letters (bank + country) then alphanumeric location/branch.
	private static final Pattern SWIFT_PATTERN =
			Pattern.compile("^[A-Z]{6}[A-Z0-9]{2}([A-Z0-9]{3})?$");

	// IBAN shape: 2-letter country + 2 check digits + 11–30 alphanumerics (total 15–34).
	// Only an account that LOOKS like an IBAN is mod-97 checked; plain account numbers pass through.
	private static final Pattern IBAN_SHAPE =
			Pattern.compile("^[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}$");

	@SneakyThrows
	private void validateTelegraphicTransfer(Transaction transaction, Currency sourceAccountCurrency) {

		var telegraphicTransferRequest = transaction.getTelegraphicTransferRequest();
		if (telegraphicTransferRequest == null) {
			throw new ValidationException("Telegraphic transfer details are required");
		}
		if (!StringUtils.hasText(transaction.getBeneficiaryName())) {
			throw new ValidationException("Beneficiary name is required");
		}
		if (!StringUtils.hasText(transaction.getBeneficiaryAccount())) {
			throw new ValidationException("Beneficiary account or IBAN is required");
		}
		validateIbanIfPresent(transaction.getBeneficiaryAccount());
		if (!StringUtils.hasText(transaction.getBeneficiaryBankName())) {
			throw new ValidationException("Beneficiary bank is required");
		}
		validateSwiftCode(transaction.getBeneficiaryBankSwiftCode(), "Beneficiary bank SWIFT code");
		if (!StringUtils.hasText(telegraphicTransferRequest.getBeneficiaryCountry())
				|| !StringUtils.hasText(telegraphicTransferRequest.getBeneficiaryTown())) {
			// Structured minimum per ISO 20022/FATF R16 — country + town, never one free-text blob.
			throw new ValidationException("Beneficiary country and town are required");
		}
		// International Banking requires the FULL structured address on the SWIFT message, not just the
		// ISO 20022 minimum above — an incomplete address is the commonest cause of a returned wire.
		if (!StringUtils.hasText(telegraphicTransferRequest.getBeneficiaryStreet())) {
			throw new ValidationException("Beneficiary street is required");
		}
		if (!StringUtils.hasText(telegraphicTransferRequest.getBeneficiaryBuildingName())) {
			throw new ValidationException("Beneficiary building name is required");
		}
		if (!StringUtils.hasText(telegraphicTransferRequest.getBeneficiarySuburb())) {
			throw new ValidationException("Beneficiary suburb is required");
		}
		// A fixed goods/services choice (PurposeOfPayment) — an unrecognised value already fails
		// enum deserialization at the controller, so only presence is checked here.
		if (telegraphicTransferRequest.getPurposeOfPayment() == null) {
			throw new ValidationException("Purpose of payment is required");
		}
		if (telegraphicTransferRequest.getChargeType() == null) {
			throw new ValidationException("Charge type is required");
		}
		validatePaymentBasis(telegraphicTransferRequest);
		if (!StringUtils.hasText(telegraphicTransferRequest.getDestinationCurrency())
				|| serviceConfig.getTelegraphicTransferSupportedCurrencies().stream()
						.noneMatch(c -> c.equalsIgnoreCase(telegraphicTransferRequest.getDestinationCurrency()))) {
			throw new ValidationException("Destination currency is not supported for telegraphic transfers");
		}
		if (telegraphicTransferRequest.getSourceOfFunds() == null) {
			throw new ValidationException("Source of funds is required");
		}
		// Whether the amount is the debit-side or the beneficiary-side figure — without it
		// International Banking cannot tell which side of the conversion the client fixed.
		if (telegraphicTransferRequest.getAmountBasis() == null) {
			throw new ValidationException("Amount basis is required");
		}
		// Every downstream surface (approver views, BO review, PDF, CSV, IB emails) reads
		// amount + Transaction.currency together, so the currency must match the side the basis
		// fixes — the UI guarantees this, but the record International Banking hand-processes
		// must not trust the browser.
		if (transaction.getCurrency() == null) {
			throw new ValidationException("Amount currency is required");
		}
		if (AmountBasis.DEBIT_AMOUNT == telegraphicTransferRequest.getAmountBasis()
				&& sourceAccountCurrency != null && sourceAccountCurrency != transaction.getCurrency()) {
			throw new ValidationException(
					"Amount currency must match the source account currency when fixing the amount to deduct");
		}
		if (AmountBasis.BENEFICIARY_AMOUNT == telegraphicTransferRequest.getAmountBasis()
				&& !transaction.getCurrency().name()
						.equalsIgnoreCase(telegraphicTransferRequest.getDestinationCurrency())) {
			throw new ValidationException(
					"Amount currency must match the transfer currency when fixing the amount the beneficiary receives");
		}
		if (StringUtils.hasText(telegraphicTransferRequest.getPurposeCode())
				&& !CollectionUtils.isEmpty(serviceConfig.getTelegraphicTransferPurposeCodes())
				&& serviceConfig.getTelegraphicTransferPurposeCodes().stream()
						.noneMatch(c -> c.equalsIgnoreCase(telegraphicTransferRequest.getPurposeCode()))) {
			throw new ValidationException("Purpose code is not recognised");
		}
		if (telegraphicTransferRequest.isHasIntermediaryBank()) {
			if (!StringUtils.hasText(telegraphicTransferRequest.getIntermediaryBankName())) {
				throw new ValidationException("Intermediary bank is required");
			}
			validateSwiftCode(telegraphicTransferRequest.getIntermediaryBankSwiftCode(), "Intermediary bank SWIFT code");
			if (telegraphicTransferRequest.getIntermediaryBankSwiftCode()
					.equalsIgnoreCase(transaction.getBeneficiaryBankSwiftCode())) {
				throw new ValidationException("Intermediary bank must differ from the beneficiary bank");
			}
		}
		if (CollectionUtils.isEmpty(transaction.getAttachmentSessionIds())) {
			throw new ValidationException("At least one supporting document is required");
		}
	}

	/**
	 * The payment basis decides which trade references the customer must supply — International
	 * Banking reads them against the invoice and the Bill of Entry at review, so a missing one sends
	 * the request back. Advance payments settle goods not yet delivered (hence the delivery period
	 * and the full/part split); credit terms settle goods already imported (hence the Bill of Entry).
	 */
	@SneakyThrows
	private void validatePaymentBasis(TelegraphicTransferRequest request) {
		if (request.getPaymentBasis() == null) {
			throw new ValidationException("Payment basis is required");
		}
		switch (request.getPaymentBasis()) {
			case ADVANCE_PAYMENT -> {
				if (request.getPaymentType() == null) {
					throw new ValidationException("Payment type is required for advance payments");
				}
				if (!StringUtils.hasText(request.getInvoiceNo())) {
					throw new ValidationException("Invoice number is required for advance payments");
				}
				if (request.getDeliveryPeriodDays() == null) {
					throw new ValidationException("Delivery period is required for advance payments");
				}
				if (request.getDeliveryPeriodDays() <= 0) {
					throw new ValidationException("Delivery period must be greater than 0 days");
				}
			}
			case CREDIT_TERMS -> {
				if (!StringUtils.hasText(request.getInvoiceNo())) {
					throw new ValidationException("Invoice number is required for credit terms payments");
				}
				if (!StringUtils.hasText(request.getBillOfEntryNo())) {
					throw new ValidationException("Bill of Entry number is required for credit terms payments");
				}
			}
		}
	}

	/**
	 * Clears the references that belong to the basis the customer did NOT choose. The wizard hides
	 * those inputs, but a customer who fills one basis, switches, and submits still carries the stale
	 * value in the payload — persisting it would show International Banking a Bill of Entry on an
	 * advance payment. Run immediately before the save, so what reaches the reviewer is exactly what
	 * the chosen basis allows.
	 */
	private void applyPaymentBasis(TelegraphicTransferRequest request) {
		if (PaymentBasis.ADVANCE_PAYMENT == request.getPaymentBasis()) {
			request.setBillOfEntryNo(null);
		} else if (PaymentBasis.CREDIT_TERMS == request.getPaymentBasis()) {
			request.setPaymentType(null);
			request.setDeliveryPeriodDays(null);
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

	/**
	 * Validates the beneficiary account as an IBAN only when it is IBAN-shaped (country + check digits +
	 * body). Many corridors use plain account numbers, so a non-IBAN value passes untouched — but a value
	 * that looks like an IBAN must have a valid mod-97 check digit, catching typos before a costly SWIFT repair.
	 */
	@SneakyThrows
	private void validateIbanIfPresent(String account) {
		var candidate = account.trim().replaceAll("\\s", "").toUpperCase();
		if (!IBAN_SHAPE.matcher(candidate).matches()) {
			return; // not IBAN-shaped — treat as a plain account number
		}
		if (!isValidIbanChecksum(candidate)) {
			throw new ValidationException("Beneficiary IBAN is invalid — please check the account number");
		}
	}

	/** ISO 13616 mod-97 check: move the first four characters to the end, map letters A–Z to 10–35,
	 *  and confirm the resulting number mod 97 equals 1. Uses a running remainder (no BigInteger). */
	private boolean isValidIbanChecksum(String iban) {
		var rearranged = iban.substring(4) + iban.substring(0, 4);
		long remainder = 0;
		for (int i = 0; i < rearranged.length(); i++) {
			char c = rearranged.charAt(i);
			int value = Character.isLetter(c) ? c - 'A' + 10 : c - '0';
			remainder = value > 9 ? (remainder * 100 + value) % 97 : (remainder * 10 + value) % 97;
		}
		return remainder == 1;
	}

	/** TT Email #1 — fires once the request lands in the back-office review queue. */
	private void notifyBackOfficeOfTelegraphicTransfer(Transaction transaction, String participantName) {

		var recipients = systemSettingService.getRecipients(RecipientList.TELEGRAPHIC_TRANSFER_NOTIFICATION);
		if (!systemSettingService.isTelegraphicTransferNotificationsEnabled() || !recipients.hasTo()) {
			log.warn("TT notifications disabled or no recipients configured — back office NOT emailed for {}",
					transaction.getId());
			return;
		}

		var subject = String.format("New Telegraphic Transfer Request - %s", transaction.getReference());
		var content = getTelegraphicTransferRequestSubmittedEmailNotification(transaction, participantName);
		try {
			notificationService.sendEmail(recipients.toArray(), recipients.ccArray(), subject, content, true);
		} catch (Exception e) {
			// The review is already committed and queued — a mail outage must not surface as a
			// failed approval to the client. Back office still sees the request in their list.
			log.error("Failed to email back office about telegraphic transfer {}: {}",
					transaction.getId(), e.getMessage());
		}
	}

	/**
	 * Which of the two ZIMRA domestic-tax rules a payment breaks, or null when it passes: the participant
	 * must be registered, the source must be one of ITS nominated accounts, and the TIN paid to (it rides
	 * beneficiaryAccount) must be the registered one. One predicate for capture AND dispatch, so a payment
	 * captured before the client changed its registration cannot pay under the old one.
	 *
	 * <p>A null account is a refusal: no batch or standing-order producer emits a UTILITY payment (the
	 * standing-order emitter refuses anything but INTERNAL / RTGS / ZIPIT), and the one back-office
	 * producer — the bank paying its own tax — sources a LINKED account of the back-office participant
	 * exactly as a client does. So a caller with no linked account is not a legitimate path to this rail.
	 * The participant is whoever owns the payment: a corporate, or the back-office participant itself.
	 */
	private static String zimraDomesticTaxRefusal(zw.co.innbucks.online.banking.domain.model.Participant participant,
	                                              ClientAccount account, String tin) {

		if (participant == null || !StringUtils.hasText(participant.getTin())) {
			return "Register your ZIMRA tax accounts first";
		}
		if (account == null || !account.isZimraTaxAccount()) {
			return "This account is not registered for ZIMRA tax payments";
		}
		if (!StringUtils.hasText(tin) || !tin.trim().equals(participant.getTin().trim())) {
			return "Tax can only be paid to your registered TIN";
		}
		return null;
	}

	/** The capture-time half of the rule above: a soft refusal, recorded like the feature-off one. */
	private ActionResponseDto validateZimraDomesticTax(Transaction transaction,
	                                                   zw.co.innbucks.online.banking.domain.model.Participant participant,
	                                                   ClientAccount account) {

		if (ClientFeature.ZIMRA_DOMESTIC_TAX != featureGate(transaction)) {
			return null;
		}
		var refusal = zimraDomesticTaxRefusal(participant, account, transaction.getBeneficiaryAccount());
		if (refusal == null) {
			return null;
		}
		log.warn("ZIMRA domestic tax refused for clientId: {}, requestedBy: {}: {}",
				transaction.getClientId(), WebUtil.getUserFullName(), refusal);
		auditEventPublisher.publishDenied(AuditAction.TRANSACTION_INITIATED, refusal, transactionDetails(transaction));
		return ActionResponseDto.builder()
				.responseCode(ResponseCodes.INVALID_REQUEST)
				.responseDescription(refusal)
				.build();
	}

	@SneakyThrows
	private void enrichUtilityTransaction(Transaction transaction,
	                                      zw.co.innbucks.online.banking.domain.model.Participant participant) {

		// ZIMRA and other non-airtime providers: provider is set from the frontend
		if (isUtilityProvider(transaction.getProvider())) {

			if (!StringUtils.hasText(transaction.getBeneficiaryAccount())) {
				throw new ValidationException("Beneficiary account is required");
			}

			var product = transaction.getProviderProduct();
			if ("DOMESTIC_TAX".equalsIgnoreCase(product)) {
				// The registered taxpayer's name, never whatever the browser put in beneficiaryName.
				var taxpayerName = StringUtils.hasText(participant.getTaxpayerName())
						? participant.getTaxpayerName() : "";
				transaction.setBeneficiaryName(taxpayerName);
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
		var products = systemSettingService.getAirtimeProducts().get(provider);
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

		return repository.findAllByTypeAndExtendedTypeAndResponseCodeAndProcessedBetweenOrderByProcessedAsc(
				type, extendedType, "000", startDateTime, endDateTime);
	}

	@Override
	@Transactional(readOnly = true)
	public List<Transaction> getPayrollTransactions(LocalDateTime startDateTime, LocalDateTime endDateTime) {

		return repository.findAllByTypeAndResponseCodeAndProcessedBetweenAndImttWaiverReasonOrderByProcessedAsc(
				TranType.TRANSFER, "000", startDateTime, endDateTime, "Salaries Payment");
	}

	// The daily recon extract's statuses (why each: getProcessedTransactions). A transfer still in flight
	// appears on the day it was sent as PROCESSING, and again on the day it is settled with its final code —
	// every settle re-stamps processed.
	private static final List<TranStatus> RECON_EXTRACT_STATUSES =
			List.of(TranStatus.COMPLETED, TranStatus.ERROR, TranStatus.PROCESSING);

	/**
	 * Everything that reached a terminal outcome in the window, for the daily recon extract — the
	 * SETTLED and the FAILED alike, each carrying its response code so recon can tell them apart.
	 *
	 * <p>ERROR belongs here as much as COMPLETED: a failed RTGS/INTERNAL transfer already lands
	 * terminal-COMPLETED with a non-"000" code (COMPLETED means finished, not paid) and so has always
	 * been in this report, but ZIPIT maps its failures to ERROR — which used to drop them out of the
	 * extract entirely. Those are precisely the entries whose money can be sitting in a suspense account:
	 * a bulk child that failed after its basket was debited is not refunded automatically. Recon is who
	 * finds that money, and it cannot find what it is never shown.
	 *
	 * <p>PROCESSING belongs here too, for the same reason: a held wallet line and a ZIPIT in flight have
	 * already been sent — money may have moved — and are stamped {@code processed} when the upstream's
	 * non-answer comes back (the dispatch stamps it in its finally). A dispatch still mid-call is not stamped,
	 * so it is not admitted. Such a row carries its in-flight code (009/096), or none for a ZIPIT whose reply
	 * was lost; every column of the extract tolerates the blanks.
	 */
	@Override
	@Transactional(readOnly = true)
	public List<Transaction> getProcessedTransactions(LocalDateTime startDateTime, LocalDateTime endDateTime) {

		return repository.findAllByStatusInAndProcessedBetweenOrderByProcessedAsc(
				RECON_EXTRACT_STATUSES, startDateTime, endDateTime);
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

		// In flight is not failed: see the repository method.
		return repository.findAllByClientIdAndBatchIdAndResponseCodeNotAndStatusNotOrderByCreatedDesc(clientId, batchId,
				"000", TranStatus.PROCESSING);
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
	public List<Transaction> getProcessingZipitTransactions(LocalDateTime olderThan, int limit) {
		return repository.findAllByStatusAndExtendedTypeAndUpdatedBeforeAndReconciliationAttemptsLessThanOrderByUpdatedAsc(
				TranStatus.PROCESSING, ZIPIT, olderThan, serviceConfig.getZipitReconciliationMaxAttempts(),
				PageRequest.of(0, limit));
	}

	@Override
	public Transaction reconcileZipitTransaction(Transaction transaction) {
		// Poll zimswitch-integration for the definitive outcome of a ZIPIT send left PROCESSING (async
		// 009, a Feign timeout, or an unknown code). ENQUIRY is read-only and safe to REPEAT — we NEVER
		// re-send the transfer (a resend duplicates to 094). Contract: ENQUIRY / TRANSACTION /
		// originalReference → 000 settled, 006 failed, 025 never received (safe to fail), 009 still
		// processing (leave for a later cycle). Any other code — 004 included — is not a verdict.
		var enquiry = TransactionDto.builder()
				.currency(transaction.getCurrency())
				.messageType(MessageType.REQUEST)
				.transactionType(TransactionTypeDto.ENQUIRY)
				.extendedType(ExtendedTypeDto.TRANSACTION)
				.reference(transaction.getReference())
				.originalReference(transaction.getReference())
				.additionalData(new HashMap<>())
				.build();

		var response = zimSwitchClient.postTransaction(enquiry);
		var code = response.getResponseCode();

		if (ResponseCodes.TRAN_SUCCESS.equals(code)) {
			transaction.setStatus(TranStatus.COMPLETED);
			transaction.setResponseCode(code);
			transaction.setResponseDescription(response.getResponseDescription());
			// The switch RRN is the only handle treasury has on this leg, and a send that timed out never
			// got one back — the ENQUIRY response is our single chance to capture it. Guarded so a response
			// without a reference can never blank one we already hold from the original send.
			if (StringUtils.hasText(response.getUpstreamReference())) {
				transaction.setUpstreamReference(response.getUpstreamReference());
			}
			transaction.setNotificationStatus(NotificationStatus.NOT_REQUIRED);
			transaction.setProcessed(LocalDateTime.now());
			var settled = put(transaction);
			recordTransactionOutcome(settled);      // the outcome the dispatch could not know
			sendTransactionConfirmation(settled);   // customer receipt, same as the synchronous path
			return settled;
		}

		if (ResponseCodes.TRAN_PROCESSING_ERROR.equals(code)) {
			// The switch DECLINED it — an answer, not an error. Terminal-COMPLETED carrying the non-"000"
			// code, exactly as a declined RTGS or internal transfer lands: the UI paints it "TRAN FAILED"
			// and the audit trail records a FAILURE, both off the CODE.
			// The upstream's own reason wins when it gave one — it is the only thing that tells the customer
			// what actually went wrong ("Invalid account at POSB"). Otherwise the house failure description.
			transaction.setStatus(TranStatus.COMPLETED);
			transaction.setResponseCode(code);
			transaction.setResponseDescription(StringUtils.hasText(response.getResponseDescription())
					? response.getResponseDescription() : TRANSFER_FAILED_DESCRIPTION);
			transaction.setProcessed(LocalDateTime.now());
			var failed = put(transaction);
			recordTransactionOutcome(failed);
			return failed;
		}

		if (ResponseCodes.TRAN_ORIGINAL_NOT_FOUND.equals(code)) {
			// 025 — zimswitch has no record of the reference, so the send never reached it. THIS one IS an
			// error: there is no verdict to report, the payment simply never happened on our way out.
			// The customer is told the transfer failed, in the words every other failed transfer uses; WHY
			// (the switch never saw it) is our plumbing and lives in the logs and the audit trail.
			transaction.setStatus(TranStatus.ERROR);
			transaction.setResponseCode(code);
			transaction.setResponseDescription(TRANSFER_FAILED_DESCRIPTION);
			transaction.setProcessed(LocalDateTime.now());
			var failed = put(transaction);
			recordTransactionOutcome(failed);
			return failed;
		}

		// 009 / 096 / any other code — still in flight. Leave PROCESSING (the outcome is genuinely unknown and money
		// may have moved) and re-check on a later cycle, but COUNT the attempt and persist it: zimswitch
		// answers 009 forever for a DEBIT_FAILED row, so without a cap that row is enquired for eternity at
		// the head of the oldest-first, page-limited queue and eventually starves newer PROCESSING sends.
		var attempts = transaction.getReconciliationAttempts() + 1;
		transaction.setReconciliationAttempts(attempts);

		if (attempts >= serviceConfig.getZipitReconciliationMaxAttempts()) {
			// Parked. The poller query filters on the attempt count, so this is the last enquiry this row
			// will ever get — which is also what makes this alert fire exactly once instead of every cycle.
			// The status stays PROCESSING because that is still the truth: only back office can settle it,
			// by hand, against the switch.
			log.error("ZIPIT transaction {} still unresolved (code {}) after {} enquiries — parked and no longer "
							+ "polled; back office must reconcile it against the switch",
					transaction.getReference(), code, attempts);
			return put(transaction);
		}

		var escalateAfter = LocalDateTime.now().minusHours(serviceConfig.getZipitReconciliationEscalationHours());
		var age = transaction.getProcessed() != null ? transaction.getProcessed() : transaction.getUpdated();
		// Past the escalation window, warn back office — but throttled, not on every cycle, or one stuck
		// transfer buries the log for the two days it takes to reach the attempt cap.
		if (age != null && age.isBefore(escalateAfter) && attempts % ESCALATION_LOG_EVERY_N_ATTEMPTS == 0) {
			log.error("ZIPIT transaction {} still unresolved (code {}) after {}h and {} enquiries — back office "
							+ "reconciliation required",
					transaction.getReference(), code, serviceConfig.getZipitReconciliationEscalationHours(), attempts);
		} else {
			log.info("ZIPIT transaction {} still processing (code {}, enquiry {}) — will re-check",
					transaction.getReference(), code, attempts);
		}
		return put(transaction);
	}

	@Override
	@Transactional(readOnly = true)
	public List<Transaction> getHeldWalletTransactions(LocalDateTime updatedBefore, int limit) {
		return repository.findHeldWalletLinesToEnquire(updatedBefore,
				serviceConfig.getWalletOutcomeEnquiryMaxAttempts(), PageRequest.of(0, limit));
	}

	@Override
	public int claimHeldWalletEnquiry(String transactionId, LocalDateTime updatedBefore, LocalDateTime now) {
		return repository.claimHeldWalletLineForEnquiry(transactionId, updatedBefore,
				serviceConfig.getWalletOutcomeEnquiryMaxAttempts(), now);
	}

	// NOT_SUPPORTED: no DB connection is held across the enquiry's Feign call; the settle writes in its own
	// short transactions.
	@Override
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public Optional<Transaction> reconcileHeldWalletTransaction(Transaction transaction) {

		// ENQUIRY is read-only and safe to repeat. The consent id is the key: the line's own reference is
		// shared by every line of a bulk batch. The accounts are the wallet leg's, as the original leg sent them.
		var consentId = transaction.getUpstreamReference();
		var enquiry = TransactionDto.builder()
				.currency(transaction.getCurrency())
				.amount(TransactionUtil.getAmountInMinorCurrency(transaction.getAmount()))
				.channel(Channel.WEB)
				.messageType(MessageType.REQUEST)
				.transactionType(TransactionTypeDto.ENQUIRY)
				.extendedType(ExtendedTypeDto.TRANSACTION)
				.reference(transaction.getReference())
				.originalReference(transaction.getReference())
				.originalUpstreamReference(consentId)
				.destinationAccount(transaction.getBeneficiaryAccount())
				.additionalData(new HashMap<>())
				.build();
		if (ExtendedType.BANK_TO_WALLET == transaction.getExtendedType()) {
			enquiry.setSourceAccount(serviceConfig.getBankToWalletSuspense());
		} else {
			enquiry.setSourceAccount(transaction.getSourceAccount());
			enquiry.setParticipantId(serviceConfig.getWalletToBankParticipantId());
		}

		TransactionDto response;
		try {
			response = walletClient.postTransaction(enquiry);
		} catch (Exception e) {
			log.warn("Wallet outcome enquiry for transaction {} failed — still held", transaction.getId(), e);
			return Optional.empty();
		}

		var verdict = WalletLegVerdict.of(response, consentId);
		if (WalletLegVerdict.IN_PROGRESS == verdict) {
			log.info("Transaction {} wallet outcome still unknown (code {})", transaction.getId(),
					response == null ? null : response.getResponseCode());
			return Optional.empty();
		}
		return settle(transaction.getId(), verdict, response.getUpstreamReference(),
				response.getResponseDescription(), false, null);
	}

	/**
	 * The lifecycle is on WalletLegOutcome. Which leg the verdict is about follows from where the line stands:
	 * a bank-to-wallet's or an unclaimed wallet-to-bank's is the WALLET leg's; a wallet-to-bank already claimed
	 * for its bank credit (credit code "009") is past the wallet's answer, so a verdict on it can only be the
	 * BANK credit's, established by hand — the enquiry never settles that state (see settle).
	 */
	// NOT_SUPPORTED: every write is a guarded UPDATE in its own short transaction, the reload after it reads
	// the committed row rather than a managed copy, and no connection is held across the bank credit call.
	@Override
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public Optional<Transaction> settleHeldWalletLeg(String transactionId, WalletLegVerdict verdict,
	                                                 String upstreamReference, String description) {
		return settle(transactionId, verdict, upstreamReference, description, true, null);
	}

	@Override
	@Transactional(readOnly = true)
	public Page<HeldWalletTransferDto> getHeldWalletTransfers(Pageable pageable) {
		var page = repository.findHeldPayments(pageable);
		// One read per client on the page, not per line: a stuck bulk batch puts many lines of one client here.
		Map<String, String> clientNames = new HashMap<>();
		page.getContent().forEach(line -> clientNames.computeIfAbsent(line.getClientId(), this::clientName));
		return page.map(line -> {
			var row = HeldWalletTransferDto.from(line, clientNames.get(line.getClientId()),
					checkingAutomatically(line));
			// What answering "the bank account was not credited" will do, so the screen can say it first.
			row.setWalletRefundAutomatic(refundsWalletDebit(line, null));
			// And what answering "not paid" will do for a batch entry: its share of the basket's debit is handed
			// back by itself, or is back office's to move by hand.
			row.setBankRefundAutomatic(refundsBulkEntry(line));
			return row;
		});
	}

	/**
	 * Will an enquiry job still ask about this held payment? Mirrors each job's candidate query (enabled, under
	 * its cap, and for a wallet line a consent id to ask by and no claimed bank credit), so a payment is either
	 * the job's or back office's, never both: an officer's "not received" can be true only for now.
	 */
	private boolean checkingAutomatically(Transaction line) {
		if (UtilityPaymentOutcome.isHeld(line)) {
			return serviceConfig.isUtilityOutcomeEnquiryEnabled()
					&& line.getReconciliationAttempts() < serviceConfig.getUtilityOutcomeEnquiryMaxAttempts();
		}
		return WalletLegOutcome.isHeld(line)
				&& serviceConfig.isWalletOutcomeEnquiryEnabled()
				&& StringUtils.hasText(line.getUpstreamReference())
				&& line.getReconciliationAttempts() < serviceConfig.getWalletOutcomeEnquiryMaxAttempts()
				&& (ExtendedType.BANK_TO_WALLET == line.getExtendedType()
						? !WalletLegOutcome.isInProgress(line.getDebitResponseCode())
						: line.getCreditResponseCode() == null);
	}

	@Override
	@Transactional(readOnly = true)
	public long countHeldWalletTransfers() {
		return repository.countHeldPayments();
	}

	@Override
	@Transactional(readOnly = true)
	public List<Transaction> getHeldUtilityPayments(LocalDateTime heldBefore, LocalDateTime updatedBefore, int limit) {
		return repository.findHeldUtilityPaymentsToEnquire(heldBefore, updatedBefore,
				serviceConfig.getUtilityOutcomeEnquiryMaxAttempts(), PageRequest.of(0, limit));
	}

	@Override
	public int claimHeldUtilityEnquiry(String transactionId, LocalDateTime heldBefore, LocalDateTime updatedBefore,
	                                   LocalDateTime now) {
		return repository.claimHeldUtilityPaymentForEnquiry(transactionId, heldBefore, updatedBefore,
				serviceConfig.getUtilityOutcomeEnquiryMaxAttempts(), now);
	}

	// NOT_SUPPORTED: no DB connection is held across the enquiry's Feign call; each write is its own short
	// guarded UPDATE.
	@Override
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public Optional<Transaction> reconcileHeldUtilityPayment(Transaction payment) {

		// ENQUIRY is read-only and is the ONLY thing ever repeated: the payment itself is never re-posted.
		var enquiry = TransactionDto.builder()
				.currency(payment.getCurrency())
				.channel(Channel.WEB)
				.messageType(MessageType.REQUEST)
				.transactionType(TransactionTypeDto.ENQUIRY)
				.extendedType(ExtendedTypeDto.TRANSACTION)
				.reference(payment.getReference())
				.originalReference(payment.getReference())
				.provider(payment.getProvider())
				.providerProduct(payment.getProviderProduct())
				.additionalData(new HashMap<>())
				.build();

		TransactionDto response;
		try {
			response = utilityAggregatorClient.postTransaction(enquiry);
		} catch (Exception e) {
			log.warn("Utility payment enquiry for transaction {} failed — still held", payment.getId(), e);
			return Optional.empty();
		}

		var receipt = payment.getUpstreamReference();
		return switch (UtilityPaymentVerdict.of(response)) {
			// Exactly what a first-time success records; the answer's reference is the provider's receipt.
			case PAID -> settleHeldUtilityPayment(payment.getId(), TranStatus.COMPLETED, ResponseCodes.TRAN_SUCCESS,
					orExisting(response.getResponseDescription(), WALLET_LEG_PAID_DESCRIPTION),
					orExisting(response.getUpstreamReference(), receipt));
			// Never recorded, so never debited: stored as a never-received ZIPIT is.
			case NOT_FOUND -> settleHeldUtilityPayment(payment.getId(), TranStatus.ERROR,
					ResponseCodes.TRAN_ORIGINAL_NOT_FOUND, TRANSFER_FAILED_DESCRIPTION, receipt);
			case DECLINED -> settleHeldUtilityPayment(payment.getId(), TranStatus.COMPLETED, response.getResponseCode(),
					orExisting(response.getResponseDescription(), TRANSFER_FAILED_DESCRIPTION), receipt);
			case UNRESOLVED -> {
				// The aggregator's row says "unknown" and will not change by itself: polling it to the cap (36 h)
				// only delays back office. One more enquiry in case it does, then the cap.
				repository.raiseHeldUtilityPaymentAttempts(payment.getId(),
						serviceConfig.getUtilityOutcomeEnquiryMaxAttempts() - 1);
				log.warn("Utility payment {} ({}): the aggregator holds its outcome as unknown — one more enquiry, "
						+ "then back office must settle it", payment.getId(), payment.getReference());
				yield Optional.empty();
			}
			case IN_PROGRESS -> {
				log.info("Utility payment {} outcome still unknown (code {})", payment.getId(),
						response == null ? null : response.getResponseCode());
				yield Optional.empty();
			}
		};
	}

	/** One guarded write; audit and the receipt email follow only for the caller whose write landed. */
	private Optional<Transaction> settleHeldUtilityPayment(String transactionId, TranStatus status, String code,
	                                                       String description, String receipt) {
		if (repository.settleHeldUtilityPayment(transactionId, status, code, description, receipt,
				LocalDateTime.now()) == 0) {
			return notHeld(transactionId);
		}
		var settled = repository.findById(transactionId).orElseThrow();
		recordTransactionOutcome(settled);
		if (TranStatus.COMPLETED == status && ResponseCodes.TRAN_SUCCESS.equals(code)) {
			sendTransactionConfirmation(settled);
		}
		return Optional.of(settled);
	}

	/** Back office's verdict on a held utility payment. The aggregator is never called. */
	private Optional<Transaction> settleHeldUtilityPaymentByHand(Transaction payment, WalletLegVerdict verdict) {
		return WalletLegVerdict.PAID == verdict
				? settleHeldUtilityPayment(payment.getId(), TranStatus.COMPLETED, ResponseCodes.TRAN_SUCCESS,
						WALLET_LEG_PAID_DESCRIPTION, payment.getUpstreamReference())
				: settleHeldUtilityPayment(payment.getId(), TranStatus.COMPLETED, ResponseCodes.TRAN_PROCESSING_ERROR,
						TRANSFER_FAILED_DESCRIPTION, payment.getUpstreamReference());
	}

	/**
	 * Is it too soon after this held payment last changed for anyone to answer that it did not go through?
	 * service-config.held-decline-grace-seconds, counted from the row's {@code updated} — which the dispatch
	 * stamps when it holds a payment and every claim of a second leg stamps as it sends one. A row with no stamp
	 * predates all of this and is not held back.
	 */
	private boolean changedTooRecentlyToDecline(Transaction line) {
		var grace = serviceConfig.getHeldDeclineGraceSeconds();
		return grace > 0 && line.getUpdated() != null
				&& line.getUpdated().isAfter(LocalDateTime.now().minusSeconds(grace));
	}

	private String clientName(String clientId) {
		return clientId == null ? null : participantService.get(clientId).map(participant -> participant.getName()).orElse(null);
	}

	// NOT_SUPPORTED like settleHeldWalletLeg, which this drives: a paid wallet debit sends the bank credit from
	// here, and no connection may be held across that call.
	@Override
	@SneakyThrows
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public HeldWalletTransferDto settleHeldWalletLegByHand(String transactionId, WalletLegVerdict verdict,
	                                                      String reason, boolean verified,
	                                                      HeldWalletState expectedState) {

		if (WalletLegVerdict.PAID != verdict && WalletLegVerdict.DECLINED != verdict) {
			throw new ValidationException("Choose what became of the transfer");
		}
		if (!StringUtils.hasText(reason)) {
			throw new ValidationException("A reason is required to settle a transfer");
		}
		if (reason.trim().length() > 500) {
			throw new ValidationException("The reason must be 500 characters or fewer");
		}

		var line = repository.findById(transactionId)
				.orElseThrow(() -> new ResourceNotFoundException("Failed to locate linked transaction"));
		var state = HeldWalletState.of(line);
		if (state == null) {
			throw new ValidationException(NO_LONGER_HELD);
		}

		Map<String, Object> details = new LinkedHashMap<>();
		details.put("verdict", verdict);
		details.put("reason", reason.trim());
		details.put("verified", verified);
		details.put("state", state);
		details.put("expectedState", expectedState);
		details.put("reference", line.getReference());
		details.put("amount", line.getAmount());
		details.put("currency", line.getCurrency());
		details.put("clientId", line.getClientId());
		details.put("enquiryAttempts", line.getReconciliationAttempts());

		// The officer checked the system named by the state they were shown. If the job or a colleague has moved
		// the payment since (a wallet debit now confirmed, its bank credit now the question), the verdict is about
		// something nobody checked.
		if (state != expectedState) {
			auditEventPublisher.publishDenied(AuditAction.WALLET_OUTCOME_SETTLED,
					"Settle attempted on a payment whose state changed after it was checked", details);
			throw new ValidationException(CHANGED_SINCE_CHECKED);
		}
		// The job may yet find the answer the officer's check could not: "not received" can be true only for now.
		if (checkingAutomatically(line)) {
			throw new ValidationException("This payment is still being checked automatically. It can be settled "
					+ "here once those checks stop.");
		}

		// Nothing in this system knows what became of the leg — that is why the line is here. A verdict given
		// without looking refunds money that was paid, or closes a payment that never happened, so it is refused
		// outright, and the refusal is recorded before the throw.
		if (!verified) {
			auditEventPublisher.publishDenied(AuditAction.WALLET_OUTCOME_SETTLED,
					"Settle attempted without confirming the outcome at its source", details);
			throw new ValidationException(switch (state) {
				case BANK_CREDIT_UNCONFIRMED -> "Check the bank's records for this credit, then confirm to settle.";
				case BANK_DEBIT_UNCONFIRMED -> "Check the bank's records for this debit, then confirm to settle.";
				case BANK_TRANSFER_UNCONFIRMED -> "Check the bank's records for this transfer, then confirm to settle.";
				case UTILITY_PAYMENT_UNCONFIRMED -> "Check with the provider for this payment, then confirm to settle.";
				default -> "Check the wallet platform for this transfer, then confirm to settle.";
			});
		}

		// "It did not go through" is the absence of something, and straight after a send absence proves
		// nothing: a second leg that a colleague or the enquiry sent seconds ago may still be in flight (the line
		// is on the queue the whole time), and an upstream we stopped waiting for may not have finished. Declined
		// then, a credit that lands afterwards is paid AND refunded. So that answer waits out a grace period
		// from the line's last change. "It went through" is an observation, and needs none.
		if (WalletLegVerdict.DECLINED == verdict && changedTooRecentlyToDecline(line)) {
			throw new ValidationException("This payment was sent on only moments ago and may still go through. "
					+ "Check again in a few minutes before answering that it did not.");
		}

		// No description: the line takes the house wording for its outcome. The officer's reason is internal
		// and goes to the audit record only — the customer sees the transaction's description.
		var written = switch (state) {
			case UTILITY_PAYMENT_UNCONFIRMED -> settleHeldUtilityPaymentByHand(line, verdict);
			case BANK_TRANSFER_UNCONFIRMED, WALLET_TRANSFER_UNCONFIRMED -> settleHeldSingleLegByHand(line, verdict);
			default -> settle(transactionId, verdict, null, null, true, state);
		};
		if (written.isEmpty()) {
			// Nothing was written: someone settled it first, or it has moved on to its next question.
			var stateNow = repository.findById(transactionId).map(HeldWalletState::of).orElse(null);
			throw new ValidationException(stateNow != null && stateNow != state ? CHANGED_SINCE_CHECKED : NO_LONGER_HELD);
		}
		var settled = written.get();

		// Published on the caller's thread: the officer who decided is in context here and nowhere downstream.
		details.put("outcomeCode", settled.getResponseCode());
		var stillHeld = HeldWalletState.of(settled) != null;
		details.put("stillHeld", stillHeld);
		// The wallet was debited and the bank credit did not happen. This record is where the refund is kept,
		// never the customer-visible description: either its reversal is queued (the same rule the settle
		// itself applied — the bank's own answer after a resumed credit, none for back office's verdict on a
		// claimed one), or it is owed by hand.
		var refundQueued = false;
		var refundToCheck = false;
		if (!stillHeld && ExtendedType.WALLET_TO_BANK == settled.getExtendedType()
				&& ResponseCodes.TRAN_SUCCESS.equals(settled.getDebitResponseCode())
				&& !ResponseCodes.TRAN_SUCCESS.equals(settled.getResponseCode())) {
			refundQueued = refundsWalletDebit(settled,
					HeldWalletState.BANK_CREDIT_UNCONFIRMED == state ? null : settled.getResponseCode());
			// Not queued, it is OWED only if the credit is known not to have happened: back office's own verdict
			// on a claimed credit, or the bank's answer to the resumed one when that answer says so. After any
			// other answer the bank may have credited the account, and "owed" here is how it gets paid twice.
			refundToCheck = !refundQueued && HeldWalletState.BANK_CREDIT_UNCONFIRMED != state
					&& !bankSaysNotCredited(settled.getResponseCode());
			// None of these names may contain a fragment AuditSanitizer masks ("wallet", "account", "pin" …): the
			// value would be stored as "****", and this record has to say plainly which of the three it was.
			details.put(refundQueued ? "refundQueued" : refundToCheck ? "refundToCheckFirst" : "owedManualRefund", true);
		}
		// The mirror image: a bank debit confirmed here, whose wallet credit was then sent and REFUSED. The bank
		// debit is given back by the failed-transfers rule, or it is owed by hand — recorded the same way.
		var bankRefundQueued = false;
		if (!stillHeld && HeldWalletState.BANK_DEBIT_UNCONFIRMED == state && WalletLegVerdict.PAID == verdict
				&& !ResponseCodes.TRAN_SUCCESS.equals(settled.getResponseCode())) {
			bankRefundQueued = refundsBankDebit(settled, settled.getCreditResponseCode());
			// (not queued here means the wallet platform's answer is not one that says "not credited")
			refundToCheck = !bankRefundQueued;
			details.put(bankRefundQueued ? "refundQueued" : "refundToCheckFirst", true);
		}
		// A batch line paid from the basket's ONE debit: the customer paid for it, into the pool, whether or not
		// the bank then paid it out. Settled as not carried out, that money is owed back by hand — as for any
		// bulk line that fails — and "nothing moved" would be untrue.
		var declinedTransfer = !stillHeld && WalletLegVerdict.DECLINED == verdict
				&& (HeldWalletState.BANK_TRANSFER_UNCONFIRMED == state || HeldWalletState.WALLET_TRANSFER_UNCONFIRMED == state);
		if (declinedTransfer && DebitMode.BULK == settled.getDebitMode()) {
			// ... which is handed back from the pool when entries may be refunded one by one (the row was written
			// with the outcome, in settleHeldSingleLegByHand), and is owed by hand when they may not.
			var entryRefundQueued = refundsBulkEntry(settled);
			details.put(entryRefundQueued ? "refundQueued" : "owedManualRefund", true);
			bankRefundQueued = bankRefundQueued || entryRefundQueued;
			if (!entryRefundQueued) {
				log.error("Transfer {} ({}): a batch line paid from the batch's single debit was settled as not "
						+ "carried out — the customer is owed a manual refund of it", settled.getId(), settled.getReference());
				refundIsNotAutomatic(settled, "A batch entry paid for by its batch's single debit was settled as "
						+ "not carried out, and its share is not handed back automatically: the customer is owed "
						+ "a manual refund of it");
			}
		}
		// The same for a batch entry that was a bank-to-wallet credit: declined, its share of the basket's debit
		// is still in the bank's pool.
		if (!stillHeld && HeldWalletState.WALLET_CREDIT_UNCONFIRMED == state && WalletLegVerdict.DECLINED == verdict
				&& DebitMode.BULK == settled.getDebitMode()) {
			var entryRefundQueued = refundsBulkEntry(settled);
			details.put(entryRefundQueued ? "refundQueued" : "owedManualRefund", true);
			bankRefundQueued = bankRefundQueued || entryRefundQueued;
		}
		// A standing order advanced past this occurrence when it was held (a retry would have paid twice). Now
		// that it is known NOT to have been paid, nothing pays it again: say so where someone will see it.
		if (!stillHeld && WalletLegVerdict.DECLINED == verdict && StringUtils.hasText(settled.getStandingOrderId())) {
			details.put("standingOrderId", settled.getStandingOrderId());
			log.error("Standing order {}: its payment {} ({}) was settled by hand as not paid. The schedule has "
					+ "already moved on and will NOT retry it — the customer must be told", settled.getStandingOrderId(),
					settled.getId(), settled.getReference());
		}
		auditEventPublisher.publishSuccess(AuditAction.WALLET_OUTCOME_SETTLED, AUDIT_RESOURCE_TYPE,
				settled.getId(), details);
		log.info("Held payment {} settled by hand as {} by {} ({})", settled.getId(), verdict,
				WebUtil.getUserFullName(), state);

		var answer = HeldWalletTransferDto.from(settled, clientName(settled.getClientId()),
				checkingAutomatically(settled));
		answer.setWalletRefundAutomatic(refundQueued);
		answer.setBankRefundAutomatic(bankRefundQueued);
		answer.setRefundToCheckFirst(refundToCheck);
		return answer;
	}

	/**
	 * @param byHand whether the verdict may settle a claimed bank credit. The enquiry's verdict is the
	 *               WALLET's: applied to a claimed credit it would declare the bank credit paid while it is
	 *               still in flight, so the enquiry passes false and leaves that state alone.
	 * @param answeredFor the state an officer was shown and checked, or null when the caller has none. A verdict
	 *               given by hand answers that ONE question. The line is read again here, and if it has moved on
	 *               in between — a colleague or the enquiry confirmed the first leg, and the second is now in
	 *               flight — the same words would be about something else: "the bank account was not debited"
	 *               must never be applied as "the wallet was not credited", which refunds a debit whose credit
	 *               is on its way. So nothing is written, and the officer is sent back to look again.
	 */
	private Optional<Transaction> settle(String transactionId, WalletLegVerdict verdict, String upstreamReference,
	                                     String description, boolean byHand, HeldWalletState answeredFor) {

		if (verdict == null || WalletLegVerdict.IN_PROGRESS == verdict) {
			return Optional.empty();
		}
		var held = repository.findById(transactionId).filter(WalletLegOutcome::isHeld);
		if (held.isEmpty()) {
			return notHeld(transactionId);
		}
		var line = held.get();
		if (answeredFor != null && answeredFor != HeldWalletState.of(line)) {
			log.info("Transaction {} moved from {} to {} before the verdict on it was applied — nothing written",
					transactionId, answeredFor, HeldWalletState.of(line));
			return Optional.empty();
		}
		var paid = WalletLegVerdict.PAID == verdict;

		if (ExtendedType.BANK_TO_WALLET == line.getExtendedType()) {
			if (WalletLegOutcome.isInProgress(line.getDebitResponseCode())) {
				// The BANK DEBIT is the open question (our mark is still on it), and the wallet has not been
				// credited. A wallet verdict says nothing about that, so only back office answers it.
				if (!byHand) {
					return Optional.empty();
				}
				return paid ? creditHeldBankToWallet(line) : declineHeldBankToWalletDebit(line);
			}
			return settleHeldBankToWallet(line, paid, upstreamReference, description);
		}
		if (line.getCreditResponseCode() == null) {
			return paid
					? creditHeldWalletToBank(line, upstreamReference, description)
					: declineHeldWalletToBank(line, upstreamReference, description);
		}
		return byHand ? settleClaimedBankCredit(line, paid, upstreamReference, description) : Optional.empty();
	}

	private Optional<Transaction> notHeld(String transactionId) {
		log.info("Transaction {} is no longer held — settled elsewhere, nothing written", transactionId);
		return Optional.empty();
	}

	/** A verdict's reference when it has one; never blanks the one the line already holds. */
	private static String orExisting(String candidate, String existing) {
		return StringUtils.hasText(candidate) ? candidate : existing;
	}

	private Optional<Transaction> settleHeldBankToWallet(Transaction line, boolean paid, String reference,
	                                                     String description) {

		var code = paid ? ResponseCodes.TRAN_SUCCESS : ResponseCodes.TRAN_PROCESSING_ERROR;
		var text = StringUtils.hasText(description) ? description
				: paid ? WALLET_LEG_PAID_DESCRIPTION : TRANSFER_FAILED_DESCRIPTION;
		var ref = orExisting(reference, line.getUpstreamReference());

		int settled;
		if (paid) {
			settled = repository.settleHeldBankToWallet(line.getId(), code, text, ref, LocalDateTime.now());
		} else {
			// The wallet credit never landed, so the bank debit is refunded. The reversal row commits WITH the
			// outcome: the failed-transaction job only looks back 2 h and a held line can be older, and because
			// the row exists the moment the decline is visible, getFailedTransactions' anti-join never selects
			// this line — the job cannot write a second one.
			// a batch entry's row waits PENDING when entries may be refunded one by one (BulkEntryRefund)
			var reversal = debitReversal(line, serviceConfig.isBulkEntryRefundEnabled());
			Integer result = transactionTemplate.execute(status -> {
				int rows = repository.settleHeldBankToWallet(line.getId(), code, text, ref, LocalDateTime.now());
				if (rows == 1) {
					safTransactionService.post(reversal);
				}
				return rows;
			});
			settled = result == null ? 0 : result;
			if (settled == 1 && TranStatus.ABORTED == reversal.getStatus()) {
				// Written off at birth: a batch entry while entries are not refunded one by one. Said once the
				// settle has committed — a settle that was rolled back has decided nothing, and the line is
				// still held. (A row that waits is recorded by whoever writes it: SafTransactionServiceImpl.post.)
				refundIsNotAutomatic(line, "A batch entry's wallet credit was settled as not made, and its share of "
						+ "the batch's debit is not handed back automatically: the customer is owed a manual "
						+ "refund of it");
			}
		}
		if (settled == 0) {
			return notHeld(line.getId());
		}

		var settledLine = repository.findById(line.getId()).orElseThrow();
		recordTransactionOutcome(settledLine);
		if (paid) {
			sendTransactionConfirmation(settledLine);
		}
		return Optional.of(settledLine);
	}

	/** A held bank-to-wallet whose bank debit back office has established never happened: nothing moved. */
	private Optional<Transaction> declineHeldBankToWalletDebit(Transaction line) {

		if (repository.settleHeldBankToWalletDebit(line.getId(), ResponseCodes.TRAN_PROCESSING_ERROR,
				TRANSFER_FAILED_DESCRIPTION, LocalDateTime.now()) == 0) {
			return notHeld(line.getId());
		}
		var settledLine = repository.findById(line.getId()).orElseThrow();
		recordTransactionOutcome(settledLine);
		return Optional.of(settledLine);
	}

	/**
	 * The bank debit is confirmed by back office, so the wallet credit is owed. Claimed first: only the caller
	 * whose claim lands sends it, and it is sent ONCE. From the claim on the line is an ordinary held
	 * bank-to-wallet awaiting its wallet credit, so every way a dispatch's credit can end is handled as it is
	 * there: paid settles it, a refusal fails it (and gives the debit back by the usual rule), "still being
	 * processed" and no answer at all both leave it held — for the wallet enquiry or back office, never a re-send.
	 */
	private Optional<Transaction> creditHeldBankToWallet(Transaction line) {

		if (repository.claimHeldBankToWalletCredit(line.getId(), WALLET_LEG_PAID_DESCRIPTION,
				LocalDateTime.now()) == 0) {
			return notHeld(line.getId());
		}

		TransactionDto creditResponse;
		try {
			var creditRequest = dispatchRequest(line, line.getReference());
			creditRequest.setChannel(Channel.WEB);
			creditResponse = Objects.requireNonNull(
					walletClient.postTransaction(walletCreditRequest(creditRequest, line)), "no response");
		} catch (Exception e) {
			log.error("Bank To Wallet {} ({}): the bank debit is confirmed but the wallet credit got no answer. It "
							+ "is NOT re-sent; the wallet credit must be confirmed against the wallet platform and the "
							+ "line settled again", line.getId(), line.getReference(), e);
			return repository.findById(line.getId());
		}

		var code = creditResponse.getResponseCode();
		if (!StringUtils.hasText(code)) {
			// A reply that says neither yes nor no is no answer: the line stays held, exactly as above.
			log.error("Bank To Wallet {} ({}): the bank debit is confirmed but the wallet platform answered the "
					+ "credit with no code. It is NOT re-sent; the wallet credit must be confirmed against the "
					+ "wallet platform and the line settled again", line.getId(), line.getReference());
			return repository.findById(line.getId());
		}
		if (WalletLegOutcome.isInProgress(code)) {
			// The wallet platform's own "still being processed": its consent id is recorded where a dispatch
			// puts it, so the enquiry can ask by it. The line stays held.
			repository.holdBankToWalletCredit(line.getId(), creditResponse.getUpstreamReference(),
					StringUtils.hasText(creditResponse.getResponseDescription())
							? creditResponse.getResponseDescription() : WALLET_IN_PROGRESS_DESCRIPTION,
					LocalDateTime.now());
			return repository.findById(line.getId());
		}
		if (ResponseCodes.TRAN_SUCCESS.equals(code)) {
			var settled = settleHeldBankToWallet(line, true, creditResponse.getUpstreamReference(),
					creditResponse.getResponseDescription());
			if (settled.isEmpty()) {
				// The wallet IS credited, yet between the claim and this write someone settled the line another
				// way (declined, it would have refunded the bank debit as well). Nothing here can undo either.
				log.error("Bank To Wallet {} ({}): the wallet platform credited the wallet but the line was settled "
						+ "elsewhere meanwhile — back office must reconcile it by hand", line.getId(), line.getReference());
				return repository.findById(line.getId());
			}
			return settled;
		}
		return settleRefusedBankToWalletCredit(line, creditResponse);
	}

	/**
	 * The wallet platform REFUSED a credit sent after the bank debit was confirmed by hand. The line ends as a
	 * dispatch's does — COMPLETED with the wallet's own code and wording — and the bank debit is given back by
	 * the rule the failed-transfers job applies to a dispatch (refundsBankDebit). The reversal row is written
	 * here, WITH the outcome: that job only looks back two hours and a held line can be older.
	 */
	private Optional<Transaction> settleRefusedBankToWalletCredit(Transaction line, TransactionDto creditResponse) {

		var code = creditResponse.getResponseCode();
		var text = StringUtils.hasText(creditResponse.getResponseDescription())
				? creditResponse.getResponseDescription() : TRANSFER_FAILED_DESCRIPTION;
		var reference = orExisting(creditResponse.getUpstreamReference(), line.getUpstreamReference());
		var refund = refundsBankDebit(line, code);

		Integer settled = transactionTemplate.execute(status -> {
			int rows = repository.settleHeldBankToWallet(line.getId(), code, text, reference, LocalDateTime.now());
			if (rows == 1 && refund) {
				safTransactionService.post(debitReversal(line));
			}
			return rows;
		});
		if (settled == null || settled == 0) {
			log.error("Bank To Wallet {} ({}): the wallet platform answered the credit {} but the line was settled "
					+ "elsewhere meanwhile — back office must reconcile it by hand", line.getId(), line.getReference(), code);
			return repository.findById(line.getId());
		}

		var settledLine = repository.findById(line.getId()).orElseThrow();
		recordTransactionOutcome(settledLine);
		if (!refund) {
			bankRefundIsBackOffices(line, code);
		}
		return Optional.of(settledLine);
	}

	/**
	 * The wallet platform has answered a bank-to-wallet's credit, and the answer is not a success. Decides, once
	 * and at the dispatch, what gives the money back:
	 * <ul>
	 *   <li>a batch entry paid for by its basket's debit: its own share, from the bulk pool (BulkEntryRefund);</li>
	 *   <li>a transfer debited on its own: the reversal of its bank debit, on the failed-transfers job's own rule
	 *       (refundsBankDebit);</li>
	 *   <li>otherwise nothing does: after an answer nobody listed the credit may still land, and a refund on
	 *       top of it pays twice. The money is out of the bank account all the same, so it is said where back
	 *       office will see it — and said as something to CHECK, never as a refund to make.</li>
	 * </ul>
	 * "Still being processed" is none of these, WHATEVER the lists say: it is not a refusal. The line is held,
	 * the credit may yet land, and its refund is decided when it is settled — a reversal queued now would be
	 * sent the moment the line was settled as paid.
	 */
	private void giveBackDeclinedBankToWallet(Transaction line, String walletAnswer) {
		if (WalletLegOutcome.isInProgress(walletAnswer)) {
			return;
		}
		if (refundsDeclinedBulkCredit(line, walletAnswer)) {
			queueBulkEntryRefund(line, "the wallet platform declined its credit (" + walletAnswer + ")");
		} else if (refundsBankDebit(line, walletAnswer)) {
			// (the failed-transfers job is the net under this one: it finds a declined credit by its saved answer)
			queueBankDebitRefund(line, "the wallet platform declined the credit (" + walletAnswer + ")",
					"The failed-transfers job queues it only for a transfer captured in the last two hours: if no "
							+ "reversal appears, the customer is owed a manual refund");
		} else if (StringUtils.hasText(walletAnswer)
				&& (DebitMode.BULK != line.getDebitMode() || refundsBulkEntry(line))) {
			// (a batch entry only while entries are refunded one by one: switched off, the LOG is silent as it
			// always was — see below)
			bankRefundIsBackOffices(line, walletAnswer);
		} else if (StringUtils.hasText(walletAnswer)) {
			// A batch entry while entries are NOT refunded one by one (or one whose money is not in the bank's
			// pool). Nothing is logged, as nothing ever was — but its share has left the customer's account, so
			// it goes on the entry's audit trail, here, whenever the batch was uploaded. (The failed-transfers
			// job writes such an entry's reversal row off only for a batch uploaded in the last two hours.)
			if (serviceConfig.getReverseDebitOnlyResponseCodes().contains(walletAnswer)) {
				refundIsNotAutomatic(line, "The wallet platform declined the batch entry's credit (" + walletAnswer
						+ "), and its share of the batch's debit is not handed back automatically: the customer is "
						+ "owed a manual refund of it");
			} else {
				refundIsNotAutomatic(line, "The wallet platform answered the batch entry's credit " + walletAnswer
						+ ", and its share of the batch's debit is not handed back automatically. Check the wallet "
						+ "platform's records: a refund is owed only if the wallet was NOT credited");
			}
		}
	}

	/**
	 * An answer from a money rail, or nothing. A reply is an answer only if it carries a response code. An empty
	 * body is not one, and neither is a body without a code: TransactionDto ignores fields it does not know, so
	 * ANY JSON parses into one — a gateway's own error page included. Either way the upstream was handed the
	 * request and what it did with it is not known, which is a hold. Reading it as a refusal is how a leg that
	 * happened comes to be refunded, and reading it as an answer left a transfer finished with no code at all.
	 */
	private static TransactionDto answered(TransactionDto reply) {
		if (reply == null) {
			throw new IllegalStateException("no response");
		}
		if (!StringUtils.hasText(reply.getResponseCode())) {
			throw new IllegalStateException("a response with no response code");
		}
		return reply;
	}

	/**
	 * Is the first leg of a transfer given back when its second leg was never sent? Only while
	 * service-config.unsent-second-leg-give-back-enabled is on AND "never left" really means the upstream never
	 * saw the request, which is true only while a request is sent once (NeverLeftProof — checked at start-up, and
	 * failing closed).
	 */
	private boolean givesUnsentSecondLegBack() {
		return serviceConfig.isUnsentSecondLegGiveBackEnabled() && neverLeftProof.holds();
	}

	/**
	 * A bank-to-wallet's money was taken — its bank debit answered, or its basket's debit paid for this entry —
	 * and the wallet credit was then never handed to the wallet platform: the request provably never left this
	 * service (WalletLegOutcome.mayHaveLeft: no instance, unknown host, connection refused), or something failed
	 * here before it could be sent. The transfer is failed either way. But this is the one failure after which
	 * nobody has to be asked whether the credit landed — it cannot have — so the first leg is given back on that
	 * fact alone, with no answer to look up on any list:
	 * <ul>
	 *   <li>a transfer debited on its own: the reversal of its bank debit, as for a refusal;</li>
	 *   <li>a batch entry paid for by its basket's debit: its own share from the bulk pool, while entries are
	 *       refunded one by one (BulkEntryRefund); otherwise it is said where back office will see it.</li>
	 * </ul>
	 * It used to end failed with the money gone, no reversal row (the failed-transfers job cannot act on a credit
	 * that has no answer) and one log line that did not name the transfer. Only while givesUnsentSecondLegBack:
	 * otherwise nothing is queued and the refund owed is logged.
	 */
	private void giveBackUnsentBankToWallet(Transaction line) {
		var batchEntry = DebitMode.BULK == line.getDebitMode();
		if (givesUnsentSecondLegBack() && batchEntry && refundsBulkEntry(line)) {
			queueBulkEntryRefund(line, "its wallet credit could not be sent");
		} else if (givesUnsentSecondLegBack() && !batchEntry) {
			queueBankDebitRefund(line, "the wallet credit could not be sent",
					"If no reversal appears, the customer is owed a manual refund");
		} else if (!neverLeftProof.holds()) {
			// The give-back is refused BECAUSE "could not be sent" proves nothing here: a request may be sent more
			// than once, and an earlier try may have reached the wallet platform. Saying a refund is owed would
			// be saying what this service has just declined to believe.
			log.error("{} {} ({}): the money was taken and the wallet credit could not be sent on the last try, but "
					+ "a request may be sent more than once here ({}), so an earlier try may have reached the wallet "
					+ "platform. Nothing is given back automatically. Check the wallet platform's records: the "
					+ "customer is owed a manual refund only if the wallet was NOT credited",
					batchEntry ? "Batch entry" : "Bank To Wallet", line.getId(), line.getReference(),
					neverLeftProof.doubt());
			refundIsNotAutomatic(line, "The money was taken and the wallet credit could not be sent on the last "
					+ "try, but a request may be sent more than once here, so an earlier try may have reached the "
					+ "wallet platform. Check the wallet platform's records: a refund is owed only if the wallet was "
					+ "NOT credited");
		} else if (batchEntry) {
			log.error("Batch entry {} of batch {}: its wallet credit could not be sent, and its share of the batch's "
					+ "debit is not handed back automatically — the customer is owed a manual refund of it",
					line.getId(), line.getBatchId());
			refundIsNotAutomatic(line, "The wallet credit could not be sent, and a batch entry's share of the "
					+ "batch's debit is not handed back automatically: the customer is owed a manual refund of it");
		} else {
			log.error("Bank To Wallet {} ({}): the bank account was debited and the wallet credit could not be sent. "
					+ "The debit is not given back automatically (service-config.unsent-second-leg-give-back-enabled "
					+ "is off) — the customer is owed a manual refund", line.getId(), line.getReference());
			refundIsNotAutomatic(line, "The bank account was debited and the wallet credit could not be sent. The "
					+ "debit is not given back automatically: the customer is owed a manual refund");
		}
	}

	/**
	 * The same for a wallet-to-bank: the wallet was debited and the bank credit was never handed to the bank. The
	 * wallet debit is given back by the wallet give-back's own rule (refundsWalletDebit, with no bank answer to
	 * judge — there was none): only while service-config.wallet-debit-reversal-enabled is on, and never a batch
	 * line. Otherwise, and while this give-back is switched off, the refund owed is logged for back office.
	 */
	private void giveBackUnsentWalletToBank(Transaction line) {
		if (givesUnsentSecondLegBack() && refundsWalletDebit(line, null)) {
			queueWalletDebitRefund(line, "the bank credit could not be sent");
		} else if (!neverLeftProof.holds()) {
			// as in giveBackUnsentBankToWallet: "could not be sent" proves nothing while a request may be sent twice
			log.error("Wallet To Bank {} ({}): the wallet was debited and the bank credit could not be sent on the "
					+ "last try, but a request may be sent more than once here ({}), so an earlier try may have "
					+ "reached the bank. Nothing is given back automatically. Check the bank's records: the customer "
					+ "is owed a manual refund only if the bank account was NOT credited", line.getId(),
					line.getReference(), neverLeftProof.doubt());
			refundIsNotAutomatic(line, "The wallet was debited and the bank credit could not be sent on the last "
					+ "try, but a request may be sent more than once here, so an earlier try may have reached the "
					+ "bank. Check the bank's records: a refund is owed only if the bank account was NOT credited");
		} else {
			walletRefundIsBackOffices(line, "the bank credit could not be sent");
		}
	}

	/**
	 * Queues the give-back of a bank-to-wallet's bank debit at dispatch, where the outcome row is still being
	 * written and cannot share its transaction — the mirror of queueWalletDebitRefund. If the row cannot be
	 * written the transfer has still failed, so that is not allowed to become an error of its own: it is logged
	 * with what back office should do next.
	 */
	private void queueBankDebitRefund(Transaction line, String why, String ifItCannotBeQueued) {
		try {
			safTransactionService.post(debitReversal(line));
			log.info("Bank To Wallet {} ({}): {} — the bank debit's reversal is queued", line.getId(),
					line.getReference(), why);
		} catch (Exception e) {
			log.error("Bank To Wallet {} ({}): {}, and the bank debit's reversal could not be queued. {}",
					line.getId(), line.getReference(), why, ifItCannotBeQueued, e);
			refundCouldNotBeQueued(line, "The bank account was debited, " + why + ", and the debit's reversal could "
					+ "not be queued. " + ifItCannotBeQueued);
		}
	}

	/**
	 * Nothing gives this money back automatically: say so where back office will see it. The wording does not say
	 * a refund is owed. The answer is one nobody listed as "definitely not credited", so the wallet may yet have
	 * been credited — and a refund made by hand on the strength of this line would then pay twice.
	 */
	private void bankRefundIsBackOffices(Transaction line, String walletAnswer) {
		log.error("Bank To Wallet {} ({}): the money left the {} but the wallet platform answered the credit {}, "
				+ "which is not an answer that is refunded automatically. Check the wallet platform's records: the "
				+ "customer is owed a manual refund only if the wallet was NOT credited", line.getId(),
				line.getReference(), DebitMode.BULK == line.getDebitMode() ? "batch's debit" : "bank account",
				walletAnswer);
		refundIsNotAutomatic(line, "The wallet platform answered the credit " + walletAnswer + ", which is not an "
				+ "answer that is refunded automatically. Check the wallet platform's records: a refund is owed "
				+ "only if the wallet was NOT credited");
	}

	/**
	 * The same for a batch entry the BANK was asked to pay out of the pool and refused, with no refund queued:
	 * the answer is not one listed as "definitely not paid" (service-config.bulk-entry-refund-response-codes) —
	 * something to check — or it is listed and entries are simply not refunded one by one — owed.
	 * Until 2026-12-01 such an entry ended unpaid with its share still in the pool and not a word anywhere.
	 */
	private void bulkPayoutRefundIsBackOffices(Transaction entry, String bankAnswer) {
		if (serviceConfig.getBulkEntryRefundResponseCodes().contains(bankAnswer)) {
			// The answer IS one listed as "definitely not paid" — so entries are not refunded one by one, or its
			// refund would have been queued. Its share is known to be still with the bank: owed, as the wallet
			// twin says of a listed wallet answer (giveBackDeclinedBankToWallet). Nothing in the log, as ever.
			refundIsNotAutomatic(entry, "The bank refused the batch entry's payout (" + bankAnswer + "), and its "
					+ "share of the batch's debit is not handed back automatically: the customer is owed a manual "
					+ "refund of it");
			return;
		}
		if (serviceConfig.isBulkEntryRefundEnabled()) {
			// (while entries are not refunded one by one the LOG is silent, as it always was; the record is not)
			log.error("Batch entry {} of batch {} ({} {}): the bank answered its payout {}, which is not an answer "
					+ "that is refunded automatically. Check the bank's records: the customer is owed a manual "
					+ "refund of it only if the payout was NOT made", entry.getId(), entry.getBatchId(),
					entry.getCurrency(), entry.getAmount(), bankAnswer);
		}
		refundIsNotAutomatic(entry, "The bank answered the batch entry's payout " + bankAnswer + ", and its share "
				+ "of the batch's debit is not handed back automatically. Check the bank's records: a refund is "
				+ "owed only if the payout was NOT made");
	}

	/**
	 * Puts on the payment's own audit trail that its money is out and nothing gives it back by itself
	 * (RefundAudit) — the durable counterpart of the ERROR line each caller writes, which only the log keeps.
	 * A refund that IS queued needs nothing from here: its record is written with its row
	 * (SafTransactionServiceImpl.post).
	 */
	private void refundIsNotAutomatic(Transaction payment, String why) {
		auditEventPublisher.publish(RefundAudit.notAutomatic(payment, why));
	}

	/**
	 * Puts on the payment's audit trail that its refund was to be queued and the row could not be written. A
	 * failed attempt to queue, not "not automatic": where the failed-transfers job is the net under the dispatch
	 * it queues the same refund seconds later, and a record filed under "nothing gives this back" is one an
	 * officer may act on in between. {@code why} says what happens next, and when the refund is owed by hand.
	 */
	private void refundCouldNotBeQueued(Transaction payment, String why) {
		auditEventPublisher.publish(RefundAudit.couldNotBeQueued(payment, why));
	}

	/**
	 * Is a bank-to-wallet's bank debit given back automatically after the wallet platform answered its credit
	 * {@code walletAnswer}? The failed-transfers job's own rule (TransactionProcessor.processFailedTransactions):
	 * only an answer listed in service-config.reverse-debit-only-response-codes, and never a bulk line, whose
	 * reversal is written ABORTED for back office.
	 */
	private boolean refundsBankDebit(Transaction line, String walletAnswer) {
		return walletAnswer != null
				&& DebitMode.BULK != line.getDebitMode()
				&& serviceConfig.getReverseDebitOnlyResponseCodes().contains(walletAnswer);
	}

	/**
	 * A held single-request transfer (SingleLegOutcome), on back office's verdict. The upstream is never called:
	 * the transfer was sent once, and a second send is a second payment. Paid is recorded as the dispatch records
	 * a success, down to an RTGS's notice to the receiving bank; not paid means the request was never carried
	 * out, so nothing moved and nothing is refunded.
	 */
	private Optional<Transaction> settleHeldSingleLegByHand(Transaction transfer, WalletLegVerdict verdict) {

		var paid = WalletLegVerdict.PAID == verdict;
		// Read BEFORE the write, as the dispatch reads it before the bank call: failing here leaves the
		// transfer held, where failing after the write would leave an RTGS paid with no notice queued.
		var notification = paid && RTGS == transfer.getExtendedType()
				&& systemSettingService.isRtgsNotificationsEnabled()
				? NotificationStatus.PENDING : NotificationStatus.NOT_REQUIRED;

		var code = paid ? ResponseCodes.TRAN_SUCCESS : ResponseCodes.TRAN_PROCESSING_ERROR;
		var text = paid ? WALLET_LEG_PAID_DESCRIPTION : TRANSFER_FAILED_DESCRIPTION;
		int written;
		if (!paid && refundsBulkEntry(transfer)) {
			// A batch entry, paid for by its basket's debit and now known NOT to have been paid out: its refund
			// row commits WITH the outcome, so the money is on its way back the moment the entry reads failed.
			Integer rows = transactionTemplate.execute(status -> {
				int settledRows = repository.settleHeldSingleLeg(transfer.getId(), code, text, notification,
						LocalDateTime.now());
				if (settledRows == 1) {
					safTransactionService.post(BulkEntryRefund.pending(transfer));
				}
				return settledRows;
			});
			written = rows == null ? 0 : rows;
		} else {
			written = repository.settleHeldSingleLeg(transfer.getId(), code, text, notification, LocalDateTime.now());
		}
		if (written == 0) {
			return notHeld(transfer.getId());
		}
		var settled = repository.findById(transfer.getId()).orElseThrow();
		recordTransactionOutcome(settled);
		if (paid) {
			sendTransactionConfirmation(settled);
		}
		return Optional.of(settled);
	}

	private Optional<Transaction> declineHeldWalletToBank(Transaction line, String reference, String description) {

		// The wallet was never debited: nothing moved, nothing to refund.
		var text = StringUtils.hasText(description) ? description : TRANSFER_FAILED_DESCRIPTION;
		if (repository.settleHeldWalletToBankDebit(line.getId(), ResponseCodes.TRAN_PROCESSING_ERROR, text,
				orExisting(reference, line.getUpstreamReference()), LocalDateTime.now()) == 0) {
			return notHeld(line.getId());
		}
		var settledLine = repository.findById(line.getId()).orElseThrow();
		recordTransactionOutcome(settledLine);
		return Optional.of(settledLine);
	}

	/**
	 * The wallet debit is confirmed, so the bank credit is owed. Claimed first: only the caller whose claim
	 * lands sends it, and it is sent ONCE — the bank de-duplicates only briefly, so an unanswered credit is
	 * never re-sent automatically; it stays claimed for back office to confirm by hand.
	 */
	private Optional<Transaction> creditHeldWalletToBank(Transaction line, String reference, String description) {

		var debitText = StringUtils.hasText(description) ? description : WALLET_LEG_PAID_DESCRIPTION;
		if (repository.claimHeldWalletToBankCredit(line.getId(), debitText,
				orExisting(reference, line.getUpstreamReference()), LocalDateTime.now()) == 0) {
			return notHeld(line.getId());
		}

		// Exactly what processWalletToBank sends for its credit leg. Straight to the bank: processRequest would
		// route a WALLET_TO_BANK back through processWalletToBank and debit the wallet a second time.
		var creditRequest = dispatchRequest(line, line.getReference());
		creditRequest.setChannel(Channel.WEB);
		creditRequest.setSourceAccount(null);
		creditRequest.getAdditionalData().clear();

		TransactionDto creditResponse;
		try {
			creditResponse = Objects.requireNonNull(bankClient.postTransaction(creditRequest), "no response");
		} catch (Exception e) {
			log.error("Wallet To Bank {} ({}): the wallet debit is confirmed but the bank credit got no answer. It "
							+ "is NOT re-sent; back office must confirm the bank credit by hand and settle the line",
					line.getId(), line.getReference(), e);
			return repository.findById(line.getId());
		}

		var code = creditResponse.getResponseCode();
		if (!StringUtils.hasText(code)) {
			// A reply that says neither yes nor no is no answer: the line stays held, exactly as above. Read as
			// a refusal it would refund the wallet — "no code" is what refundsWalletDebit takes for back office
			// having established the outcome — on a credit the bank may well have made.
			log.error("Wallet To Bank {} ({}): the wallet debit is confirmed but the bank answered the credit with "
							+ "no code. It is NOT re-sent; back office must confirm the bank credit by hand and settle "
							+ "the line", line.getId(), line.getReference());
			return repository.findById(line.getId());
		}
		// A refusal on the list refunds the wallet, and the refund row commits WITH the outcome (see
		// settleWalletToBankCredit below).
		var refund = !ResponseCodes.TRAN_SUCCESS.equals(code) && refundsWalletDebit(line, code);
		if (settleWalletToBankCredit(line, code, creditResponse.getResponseDescription(),
				creditResponse.getUpstreamReference(),
				orExisting(creditResponse.getUpstreamReference(), line.getUpstreamReference()), refund) == 0) {
			log.error("Wallet To Bank {} ({}): the bank answered the credit {} but the line was settled elsewhere "
					+ "meanwhile — back office must reconcile it by hand", line.getId(), line.getReference(), code);
			return repository.findById(line.getId());
		}

		var settledLine = repository.findById(line.getId()).orElseThrow();
		recordTransactionOutcome(settledLine);
		if (ResponseCodes.TRAN_SUCCESS.equals(code)) {
			sendTransactionConfirmation(settledLine);
		} else if (!refund) {
			walletRefundAfterARefusal(line, code);
		}
		return Optional.of(settledLine);
	}

	/** A claimed bank credit whose outcome back office has established by hand. The bank is never called. */
	private Optional<Transaction> settleClaimedBankCredit(Transaction line, boolean paid, String reference,
	                                                      String description) {

		var code = paid ? ResponseCodes.TRAN_SUCCESS : ResponseCodes.TRAN_PROCESSING_ERROR;
		// The customer sees the house failure wording; the refund owed is back office's, in the log and the
		// hand settle's audit record.
		var text = paid
				? (StringUtils.hasText(description) ? description : WALLET_LEG_PAID_DESCRIPTION)
				: TRANSFER_FAILED_DESCRIPTION;
		// Back office has established that the credit did not happen: no bank answer to weigh.
		var refund = !paid && refundsWalletDebit(line, null);
		if (settleWalletToBankCredit(line, code, text, orExisting(reference, line.getCreditReference()),
				orExisting(reference, line.getUpstreamReference()), refund) == 0) {
			return notHeld(line.getId());
		}
		var settledLine = repository.findById(line.getId()).orElseThrow();
		recordTransactionOutcome(settledLine);
		if (paid) {
			sendTransactionConfirmation(settledLine);
		} else if (!refund) {
			walletRefundIsBackOffices(line, "the bank credit did not happen");
		}
		return Optional.of(settledLine);
	}

	/**
	 * Will this wallet-to-bank's wallet debit be given back automatically, now that its bank credit is known not
	 * to have happened? The one place that decides it, for the dispatch, the resumed credit, back office's own
	 * verdict, the queue's wording and the audit record alike.
	 *
	 * <p>Only while service-config.wallet-debit-reversal-enabled is on (it ships off: the wallet platform must
	 * accept the reversal). Never for a line funded by a batch's single debit — its reference is shared by every
	 * line of the basket, so a reversal by reference cannot name one line — which stays back office's to refund,
	 * as a bulk bank debit does.
	 *
	 * @param bankAnswer the bank's own answer to the credit, when it gave one: it must be on
	 *                   service-config.reverse-wallet-debit-response-codes, the answers that mean "definitely not
	 *                   credited". Null when back office established the outcome by hand, which needs no code.
	 */
	private boolean refundsWalletDebit(Transaction line, String bankAnswer) {
		return serviceConfig.isWalletDebitReversalEnabled()
				&& ExtendedType.WALLET_TO_BANK == line.getExtendedType()
				&& DebitMode.BULK != line.getDebitMode()
				&& (bankAnswer == null || serviceConfig.getReverseWalletDebitResponseCodes().contains(bankAnswer));
	}

	/**
	 * May a batch entry's share of its basket's single debit be handed back by itself, once the entry is known
	 * not to have been paid? Only while service-config.bulk-entry-refund-enabled is on (it ships off: the bank
	 * must accept a payout to the paying account), and only for an entry whose money IS in the bank's bulk
	 * disbursement pool (BulkEntryRefund.fundedFromTheBanksPool). The one place that decides it, for the dispatch,
	 * the hand settle, the queue's wording and the audit record alike.
	 */
	private boolean refundsBulkEntry(Transaction entry) {
		return serviceConfig.isBulkEntryRefundEnabled() && BulkEntryRefund.fundedFromTheBanksPool(entry);
	}

	/**
	 * Did the BANK refuse this batch entry's payout with an answer that means it was not paid? Only an internal
	 * transfer is paid out by the bank — a bank-to-wallet entry's credit is the wallet platform's, and its refund
	 * follows the wallet's answer, on that answer's own list (refundsDeclinedBulkCredit) — and only an answer
	 * listed in service-config.bulk-entry-refund-response-codes counts: after any other (096, a 009 of the bank's
	 * own, no code at all) the payout may still have landed, and a refund on top of it pays twice.
	 */
	private boolean refundsRefusedBulkPayout(Transaction entry, String bankAnswer) {
		return ExtendedType.INTERNAL == entry.getExtendedType()
				&& refundsBulkEntry(entry)
				&& StringUtils.hasText(bankAnswer)
				&& serviceConfig.getBulkEntryRefundResponseCodes().contains(bankAnswer);
	}

	/**
	 * Did the WALLET platform decline this batch entry's credit with an answer that means it was not credited?
	 * The same list that decides a single bank-to-wallet's refund (service-config.reverse-debit-only-response-codes):
	 * after any other answer, or none, the credit may still land, and a refund on top of it pays twice.
	 */
	private boolean refundsDeclinedBulkCredit(Transaction entry, String walletAnswer) {
		return ExtendedType.BANK_TO_WALLET == entry.getExtendedType()
				&& refundsBulkEntry(entry)
				&& StringUtils.hasText(walletAnswer)
				&& serviceConfig.getReverseDebitOnlyResponseCodes().contains(walletAnswer);
	}

	/**
	 * Queues a batch entry's refund at dispatch, where the entry's outcome is still being written and cannot
	 * share a transaction with it — the row therefore exists a beat before the entry reads as failed, and
	 * TransactionProcessor.refundBulkEntry waits for that. This is the ONLY place a dispatch queues one: an entry
	 * must never come by two rows. If the row cannot be written the refund falls to back office, loudly.
	 */
	private void queueBulkEntryRefund(Transaction entry, String why) {
		try {
			safTransactionService.post(BulkEntryRefund.pending(entry));
			log.info("Batch entry {} of batch {}: {} — its refund from the batch's debit is queued", entry.getId(),
					entry.getBatchId(), why);
		} catch (Exception e) {
			log.error("Batch entry {} of batch {}: {}, and its refund could not be queued — the customer is owed a "
					+ "manual refund of it", entry.getId(), entry.getBatchId(), why, e);
			refundCouldNotBeQueued(entry, "A batch entry was not paid (" + why + "), and its refund could not be "
					+ "queued. If no refund appears for it, the customer is owed a manual refund of it");
		}
	}

	/**
	 * Settles a wallet-to-bank's bank credit — the same guarded UPDATE as ever — and, when the wallet debit is to
	 * be given back, writes its reversal row in the SAME transaction, as settleHeldBankToWallet does for a bank
	 * debit: the refund exists the moment the failure is visible, or neither does. Returns the rows settled.
	 */
	private int settleWalletToBankCredit(Transaction line, String code, String description, String creditReference,
										 String upstreamReference, boolean refund) {
		if (!refund) {
			return repository.settleWalletToBankCredit(line.getId(), code, description, creditReference,
					upstreamReference, LocalDateTime.now());
		}
		Integer rows = transactionTemplate.execute(status -> {
			int settled = repository.settleWalletToBankCredit(line.getId(), code, description, creditReference,
					upstreamReference, LocalDateTime.now());
			if (settled == 1) {
				safTransactionService.post(debitReversal(line));
			}
			return settled;
		});
		return rows == null ? 0 : rows;
	}

	/**
	 * Queues the give-back of a wallet debit at dispatch, where the outcome row is still being written and
	 * cannot share its transaction. If the row cannot be written the refund falls back to back office, loudly:
	 * the transfer has failed either way, and the customer must not be left waiting on a refund nobody queued.
	 */
	private void queueWalletDebitRefund(Transaction line, String why) {
		try {
			safTransactionService.post(debitReversal(line));
			log.info("Wallet To Bank {} ({}): {} — the wallet debit's reversal is queued", line.getId(),
					line.getReference(), why);
		} catch (Exception e) {
			log.error("Wallet To Bank {} ({}): the wallet was debited but {}, and the wallet debit's reversal could "
					+ "not be queued — the customer is owed a manual refund", line.getId(), line.getReference(), why, e);
			refundCouldNotBeQueued(line, "The wallet was debited but " + why + ", and the wallet debit's reversal "
					+ "could not be queued. If no reversal appears, the customer is owed a manual refund");
		}
	}

	/**
	 * Nothing gives this wallet debit back automatically, and the bank credit is KNOWN not to have happened: the
	 * bank said so with an answer that means it (bankSaysNotCredited), back office established it, or the credit
	 * was never sent. Only then is the customer owed the refund. For a refusal that does not say, see
	 * walletRefundAfterARefusal.
	 */
	private void walletRefundIsBackOffices(Transaction line, String why) {
		log.error("Wallet To Bank {} ({}): the wallet was debited but {} — the customer is owed a manual refund",
				line.getId(), line.getReference(), why);
		refundIsNotAutomatic(line, "The wallet was debited but " + why + ". The debit is not given back "
				+ "automatically: the customer is owed a manual refund");
	}

	/**
	 * The bank REFUSED a wallet-to-bank's credit and the wallet debit is not given back by itself. Whether a
	 * refund is owed depends on what the bank said. Only an answer listed in
	 * service-config.reverse-wallet-debit-response-codes means "definitely not credited"; after any other — "outcome
	 * unknown", a timeout of the bank's own, a 009 — the credit may have landed, and a refund made by hand on the
	 * strength of this line would pay twice. So that one is said as something to CHECK, never as a refund to make:
	 * the mirror of bankRefundIsBackOffices.
	 */
	private void walletRefundAfterARefusal(Transaction line, String bankAnswer) {
		if (bankSaysNotCredited(bankAnswer)) {
			walletRefundIsBackOffices(line, "the bank declined the credit (" + bankAnswer + ")");
			return;
		}
		log.error("Wallet To Bank {} ({}): the wallet was debited and the bank answered the credit {}, which is not "
				+ "an answer that is refunded automatically. Check the bank's records: the customer is owed a manual "
				+ "refund only if the bank account was NOT credited", line.getId(), line.getReference(), bankAnswer);
		refundIsNotAutomatic(line, "The wallet was debited and the bank answered the credit " + bankAnswer
				+ ", which is not an answer that is refunded automatically. Check the bank's records: a refund is "
				+ "owed only if the bank account was NOT credited");
	}

	/** Did the bank answer a wallet-to-bank's credit with something that means the account was NOT credited? */
	private boolean bankSaysNotCredited(String bankAnswer) {
		return StringUtils.hasText(bankAnswer)
				&& serviceConfig.getReverseWalletDebitResponseCodes().contains(bankAnswer);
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
						.groupId(batch.getGroupId())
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

		} else if (BatchType.RTGS_TRANSFER == batch.getType() || BatchType.ZIPIT_TRANSFER == batch.getType()) {
			// RTGS and ZIPIT batches share the same CSV shape (RtgsCsvLine) and child structure —
			// only the extendedType differs, which routes the child to the right rails at dispatch.
			var childExtendedType = BatchType.ZIPIT_TRANSFER == batch.getType() ? ZIPIT : RTGS;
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
						.groupId(batch.getGroupId())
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
						.extendedType(childExtendedType)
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
	public void markDebitReversed(String transactionId) {
		repository.markDebitReversed(transactionId);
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
					.responseCode(ResponseCodes.TRAN_SUCCESS)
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

	// NOT_SUPPORTED: pure upstream enquiry, no DB access — without it the class-level
	// @Transactional holds a pooled DB connection for the whole core-banking round trip,
	// and slow upstreams can exhaust the pool. Only effective through the proxy; the
	// internal call from getAccountDetailsForLinking keeps its caller's transaction.
	@Override
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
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

	// NOT_SUPPORTED: pure upstream enquiry, no DB access — see getAccountDetails.
	@Override
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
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
					.responseCode(ResponseCodes.SUCCESS)
					.responseDescription("Approved or completed successfully")
					.reference(tranResponse.getUpstreamReference())
					.balance(balanceDto)
					.build();
		}

		return BalanceInquiryResponse.builder()
				.responseCode(ResponseCodes.REJECTED)
				.responseDescription(tranResponse.getResponseDescription())
				.build();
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

					// A BULK child is ALREADY funded: the basket total was debited to the RTGS suspense in one
					// go (processPendingBulkDebitBatches), so posting this child to bankers-realm would debit
					// the customer a SECOND time. Only the debit leg lives at the bank — the credit to the
					// other bank is a Trustlink NOTIFICATION, sent per child off its own reference by
					// processPendingSwiftTransactions. So report success and let the child fall through to
					// that notification exactly as an INDIVIDUAL RTGS transfer does.
					if (persistedTransOptional.isPresent()) {
						var persistedTransaction = persistedTransOptional.get();
						if (DebitMode.BULK == persistedTransaction.getDebitMode()
								&& Objects.nonNull(persistedTransaction.getBatchId())) {
							persistedTransaction.setDebitResponseCode(ResponseCodes.TRAN_SUCCESS);
							persistedTransaction.setDebitResponseDescription("Funded by the bulk debit");
							TransactionUtil.setResponse(tranRequest, ResponseCodes.TRAN_SUCCESS,
									"Bulk debit approved");
							return tranRequest;
						}
					}

				} else if (ExtendedTypeDto.INTERNAL == tranRequest.getExtendedType()) {
					// Sent as-is: TRANSFER + INTERNAL is the standard spelling of a wallet-to-wallet
					// transfer and veengu routes it to the same handler the old PAYMENT + NONE remap
					// reached — on its integration rail only. With that rail off veengu answers 006
					// instead of attempting its legacy path, which never worked for online banking
					// anyway (it needs a per-user profile session this channel does not hold).
					if (isWalletTransaction(tranRequest.getSourceAccount(), tranRequest.getCurrency())) {
						return walletClient.postTransaction(tranRequest);
					}

					if (persistedTransOptional.isPresent()) {
						var persistedTransaction = persistedTransOptional.get();
						if (DebitMode.BULK == persistedTransaction.getDebitMode() && Objects.nonNull(persistedTransaction.getBatchId())) {
							var request = SerializationUtils.clone(tranRequest);
							request.setExtendedType(ExtendedTypeDto.BULK_DISBURSEMENT);
							return bankClient.postTransaction(request);
						}
					}

				} else if (ExtendedTypeDto.ZIPIT == tranRequest.getExtendedType()) {
					// zimswitch-integration orchestrates BOTH legs (debit + credit) and owns all
					// reversals — online-banking stays thin like RTGS and sends ONE TRANSFER+ZIPIT
					// request. zimswitch (and bankers-realm on the debit leg) route on TRANSFER+ZIPIT
					// so the shape stays identical to every other transfer across all three services'
					// reports and logs. Wallet sources are blocked upstream (validateTransaction),
					// so this is always a bank-sourced send — NEVER fall through to bankClient below.
					return zimSwitchClient.postTransaction(tranRequest);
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

	@Override
	public TransactionDto postZipitBulkDebit(TransactionDto transactionDto) {
		// Straight to bankers-realm on purpose — see the interface javadoc. processRequest would route this
		// to zimswitch (every ZIPIT goes there), but the basket debit is a bank-side movement: customer →
		// ZimSwitch suspense GL, which bankers-realm maps from TRANSFER + ZIPIT.
		return bankClient.postTransaction(transactionDto);
	}

	private TransactionDto processBankToWallet(TransactionDto transactionDto,
	                                           Optional<Transaction> persistedTranOptional) {

		if (persistedTranOptional.isEmpty()) {
			TransactionUtil.setResponse(transactionDto, ResponseCodes.TRAN_INVALID, "Invalid transaction");
			return transactionDto;
		}

		var persistedTransaction = persistedTranOptional.get();
		// What the outer catch needs to know. Money taken and the credit never handed to the wallet platform is
		// the one failure after which nobody has to be asked whether the credit landed: it cannot have.
		boolean moneyTaken = false;
		boolean creditHandedOver = false;
		try {

			if (DebitMode.BULK == persistedTransaction.getDebitMode() && Objects.nonNull(persistedTransaction.getBatchId())) {
				//this only applies to bulk payments for now
				persistedTransaction.setDebitResponseCode(ResponseCodes.TRAN_SUCCESS);
				persistedTransaction.setDebitResponseDescription("Bulk debit approved or completed successfully");
				moneyTaken = true;                  // by its basket's debit, before this entry was dispatched
			} else {
				//process 1st leg as individual payment - bank debit
				TransactionDto debitResponse;

				try {
					var debitRequest = SerializationUtils.clone(transactionDto);
					debitRequest.setDestinationAccount(null);
					// a reply with nothing in it, or with no response code, is no answer at all (see answered)
					debitResponse = answered(bankClient.postTransaction(debitRequest));
				} catch (Exception e) {
					// Only a request that provably never left is an ordinary failure. Anything else (a read
					// timeout) may have debited the account, so the line is held and the wallet is NOT credited:
					// back office confirms the debit against the bank first. The mark on the debit is our own —
					// never the bank's "009", which is an answer — and is what says the DEBIT is the open
					// question (HeldWalletState.BANK_DEBIT_UNCONFIRMED), not the wallet credit.
					if (holdsUnansweredTransfers() && SingleLegOutcome.mayHaveExecuted(e)) {
						log.warn("Bank To Wallet {} held: no answer to the bank debit, which may have executed",
								persistedTransaction.getId(), e);
						persistedTransaction.setDebitResponseCode(WalletLegOutcome.IN_PROGRESS_CODE);
						persistedTransaction.setDebitResponseDescription(WalletLegOutcome.BANK_DEBIT_IN_PROGRESS_DESCRIPTION);
						return unansweredWalletLeg(transactionDto);
					}
					log.error("Error processing Bank To Wallet", e);
					transactionDto.setResponseCode(ResponseCodes.TRAN_PROCESSING_ERROR);
					transactionDto.setResponseDescription("Error processing request");
					return transactionDto;
				}

				persistedTransaction.setDebitResponseCode(debitResponse.getResponseCode());
				persistedTransaction.setDebitResponseDescription(debitResponse.getResponseDescription());
				persistedTransaction.setDebitReference(debitResponse.getUpstreamReference());

				if (!isSuccessful(debitResponse)) {
					return debitResponse;
				}
				moneyTaken = true;

				// The customer's account has been debited: put that on record BEFORE the wallet credit is
				// sent, or a crash between the two calls loses the only evidence the money left. A bulk
				// child has no debit of its own to record (its basket was debited up front), so it skips this.
				syncVersion(persistedTransaction, put(persistedTransaction));
			}

			//process wallet credit - 2nd leg
			var creditRequest = walletCreditRequest(transactionDto, persistedTransaction);
			TransactionDto creditResponse;
			try {
				// a reply with nothing in it, or with no response code, is no answer at all: the platform was
				// handed the credit, and what it did with it is not known (see answered)
				creditResponse = answered(walletClient.postTransaction(creditRequest));
			} catch (Exception e) {
				if (!WalletLegOutcome.mayHaveLeft(e)) {
					throw e;                        // never sent: the outer catch gives the first leg back
				}
				creditHandedOver = true;
				log.warn("Bank To Wallet {} held: no answer to the wallet credit, which may have executed",
						persistedTransaction.getId(), e);
				return unansweredWalletLeg(transactionDto);
			}
			creditHandedOver = true;

			persistedTransaction.setCreditResponseCode(creditResponse.getResponseCode());
			persistedTransaction.setCreditResponseDescription(creditResponse.getResponseDescription());
			persistedTransaction.setCreditReference(creditResponse.getUpstreamReference());
			if (!isSuccessful(creditResponse)) {
				// The money has left the bank account (or the basket's debit paid for this entry) and the wallet
				// platform has not credited the wallet. What gives it back is settled HERE, as the answer
				// arrives, and not left to the failed-transfers job: that looks back two hours from when a
				// payment was CAPTURED, so one that waited longer than that for its approver — or a batch for
				// its — would never be found. And it is settled BEFORE the answer is saved (the finally below):
				// that job finds a declined credit by its saved answer, so it can never see this line without
				// its row and write a second one.
				giveBackDeclinedBankToWallet(persistedTransaction, creditResponse.getResponseCode());
			}
			return creditResponse;

		} catch (Exception e) {
			log.error("Error processing Bank To Wallet {} ({})", persistedTransaction.getId(),
					persistedTransaction.getReference(), e);
			if (moneyTaken && !creditHandedOver) {
				giveBackUnsentBankToWallet(persistedTransaction);
			}
			transactionDto.setResponseCode(ResponseCodes.TRAN_PROCESSING_ERROR);
			transactionDto.setResponseDescription("Error processing request");
		} finally {
			//sync — the caller (processApprovedTransaction) puts this instance again
			syncVersion(persistedTransaction, put(persistedTransaction));
		}

		return transactionDto;
	}

	private TransactionDto processWalletToBank(TransactionDto transactionDto,
	                                           Optional<Transaction> persistedTranOptional) {

		if (persistedTranOptional.isEmpty()) {
			TransactionUtil.setResponse(transactionDto, ResponseCodes.TRAN_INVALID, "Invalid transaction");
			return transactionDto;
		}

		var persistedTransaction = persistedTranOptional.get();
		// As in processBankToWallet: the wallet debited and the bank credit never handed to the bank is the one
		// failure after which the credit cannot have happened.
		boolean moneyTaken = false;
		boolean creditHandedOver = false;

		try {

			TransactionDto debitResponse;

			//process wallet debit - 1st leg
			try {
				var debitRequest = SerializationUtils.clone(transactionDto);
				debitRequest.setTransactionType(TransactionTypeDto.WITHDRAWAL);
				debitRequest.setParticipantId(serviceConfig.getWalletToBankParticipantId());
				// a reply with nothing in it, or with no response code, is no answer at all (see answered)
				debitResponse = answered(walletClient.postTransaction(debitRequest));
			} catch (Exception e) {
				// Only a request that provably never left is an ordinary failure. Anything else (a read
				// timeout) may have debited the wallet, so the line is held and the bank is NOT credited.
				if (WalletLegOutcome.mayHaveLeft(e)) {
					log.warn("Wallet To Bank {} held: no answer to the wallet debit, which may have executed",
							persistedTransaction.getId(), e);
					return unansweredWalletLeg(transactionDto);
				}
				log.error("Error processing Wallet To Bank", e);
				transactionDto.setResponseCode(ResponseCodes.TRAN_PROCESSING_ERROR);
				transactionDto.setResponseDescription("Error processing request");
				return transactionDto;
			}

			persistedTransaction.setDebitResponseCode(debitResponse.getResponseCode());
			persistedTransaction.setDebitResponseDescription(debitResponse.getResponseDescription());
			persistedTransaction.setDebitReference(debitResponse.getUpstreamReference());

			// Anything but a success stops here, before the bank credit — including "still being processed",
			// which processApprovedTransaction then holds (walletLegHeld) rather than declares failed.
			if (!isSuccessful(debitResponse)) {
				return debitResponse;
			}
			moneyTaken = true;

			// The wallet has been debited: put that on record BEFORE the bank credit is sent, or a crash
			// between the two calls loses the only evidence the money left.
			syncVersion(persistedTransaction, put(persistedTransaction));

			//process bank credit - 2nd leg
			var creditRequest = SerializationUtils.clone(transactionDto);
			creditRequest.setSourceAccount(null);
			creditRequest.getAdditionalData().clear();
			TransactionDto creditResponse;
			try {
				// a reply with nothing in it, or with no response code, is no answer at all: the bank was handed
				// the credit, and the wallet debit is never given back on the strength of it (see answered)
				creditResponse = answered(bankClient.postTransaction(creditRequest));
			} catch (Exception e) {
				if (!WalletLegOutcome.mayHaveLeft(e)) {
					throw e;                        // never sent: the outer catch gives the first leg back
				}
				creditHandedOver = true;
				// The wallet is debited and the credit may have landed: calling it failed lists a batch child in
				// the Failed Payments file, and a re-upload debits the wallet again. Marked exactly as a claimed
				// credit is, so it is never enquired or re-sent and back office settles it against the bank.
				log.warn("Wallet To Bank {} held: no answer to the bank credit, which may have executed",
						persistedTransaction.getId(), e);
				persistedTransaction.setCreditResponseCode(WalletLegOutcome.IN_PROGRESS_CODE);
				persistedTransaction.setCreditResponseDescription(WalletLegOutcome.BANK_CREDIT_IN_PROGRESS_DESCRIPTION);
				return unansweredWalletLeg(transactionDto);
			}
			creditHandedOver = true;

			persistedTransaction.setCreditResponseCode(creditResponse.getResponseCode());
			persistedTransaction.setCreditResponseDescription(creditResponse.getResponseDescription());
			persistedTransaction.setCreditReference(creditResponse.getUpstreamReference());
			if (!isSuccessful(creditResponse)) {
				// The wallet is debited and the bank has said no to the credit. Queued here, as soon as the
				// refusal is known, not left to the failed-transactions sweep: that looks back two hours from
				// when a transfer was CAPTURED, and one approved later than that would never be found.
				if (refundsWalletDebit(persistedTransaction, creditResponse.getResponseCode())) {
					queueWalletDebitRefund(persistedTransaction, "the bank declined the credit");
				} else {
					walletRefundAfterARefusal(persistedTransaction, creditResponse.getResponseCode());
				}
			}
			return creditResponse;

		} catch (Exception e) {
			log.error("Error processing Wallet To Bank {} ({})", persistedTransaction.getId(),
					persistedTransaction.getReference(), e);
			if (moneyTaken && !creditHandedOver) {
				giveBackUnsentWalletToBank(persistedTransaction);
			}
			transactionDto.setResponseCode(ResponseCodes.TRAN_PROCESSING_ERROR);
			transactionDto.setResponseDescription("Error processing request");
		} finally {
			//sync — the caller (processApprovedTransaction) puts this instance again
			syncVersion(persistedTransaction, put(persistedTransaction));
		}

		return transactionDto;
	}

	/**
	 * A bank-to-wallet's wallet CREDIT leg, made from the transfer's own request. One place for the dispatch
	 * and for the credit sent after a bank debit was confirmed by hand (creditHeldBankToWallet), so the wallet
	 * platform is asked for exactly the same thing either way.
	 */
	private TransactionDto walletCreditRequest(TransactionDto transactionDto, Transaction persistedTransaction) {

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
		return creditRequest;
	}

	/**
	 * The answer for a wallet leg that was sent and never answered (it may have executed). The leg's own
	 * code and reference stay NULL — no answer exists, and inventing one would read as the wallet
	 * platform's — and the dispatch is told "still being processed", the platform's own answer for the
	 * same situation, which is what holds the line (see walletLegHeld).
	 */
	private TransactionDto unansweredWalletLeg(TransactionDto transactionDto) {
		TransactionUtil.setResponse(transactionDto, WALLET_IN_PROGRESS_CODE, WALLET_IN_PROGRESS_DESCRIPTION);
		return transactionDto;
	}

	/**
	 * Is a transfer whose request to the bank may have left and was never answered held, rather than marked
	 * failed? service-config.unanswered-transfer-hold-enabled — on unless someone has turned it off. It decides
	 * only what a dispatch does next: whatever is already held stays held, and stays settleable.
	 */
	private boolean holdsUnansweredTransfers() {
		return serviceConfig.isUnansweredTransferHoldEnabled();
	}

	/**
	 * Did a wallet-crossing dispatch end with its WALLET leg's outcome unknown? Only then is the line held
	 * (left PROCESSING) instead of finished. The in-progress code alone is not enough: the same code from
	 * a BANK leg means something else there, and a bank leg's answer must keep today's handling. Which leg answered is
	 * read off the leg codes the leg method has just recorded on this same row, so nothing extra has to be
	 * carried back: in a bank-to-wallet the wallet credit is only sent once the bank debit (or the basket)
	 * succeeded, and in a wallet-to-bank the bank credit is only sent once the wallet debit succeeded — so
	 * an in-progress answer with no bank-credit code can only be the wallet debit's. A wallet-to-bank whose
	 * bank credit got no answer carries our own in-progress mark on the credit (never the bank's own "009",
	 * which is an answer) and is held too, awaiting back office. So is a bank-to-wallet whose bank DEBIT got no
	 * answer: it carries the same kind of mark on the debit, and its wallet credit has not been sent.
	 */
	private static boolean walletLegHeld(Transaction tran, TransactionDto response) {
		if (!WalletLegOutcome.isInProgress(response.getResponseCode())) {
			return false;
		}
		return switch (tran.getExtendedType()) {
			case BANK_TO_WALLET -> ResponseCodes.TRAN_SUCCESS.equals(tran.getDebitResponseCode())
					|| (WalletLegOutcome.isInProgress(tran.getDebitResponseCode())
							&& WalletLegOutcome.BANK_DEBIT_IN_PROGRESS_DESCRIPTION.equals(tran.getDebitResponseDescription()));
			case WALLET_TO_BANK -> tran.getCreditResponseCode() == null
					|| (WalletLegOutcome.isInProgress(tran.getCreditResponseCode())
							&& WalletLegOutcome.BANK_CREDIT_IN_PROGRESS_DESCRIPTION.equals(tran.getCreditResponseDescription()));
			default -> false;
		};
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
	public Page<Transaction> getClientTransactions(String clientId, String groupId, Pageable pageable) {

		if (groupId == null) {
			return getClientTransactions(clientId, pageable);
		}
		return repository.findAllByClientIdAndGroupIdAndBatchIdIsNull(clientId, groupId, pageable);
	}

	@Override
	@Transactional(readOnly = true)
	public Page<Transaction> searchClientTransactions(String clientId, String groupId, String search, Pageable pageable) {

		if (groupId == null) {
			return searchClientTransactions(clientId, search, pageable);
		}
		search = search.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
		return repository.searchClientTransactionsByGroup(clientId, groupId, search, pageable);
	}

	@Override
	@Transactional(readOnly = true)
	public Page<Transaction> getBackOfficeTransactions(String clientId, String groupId, String search,
	                                                   boolean includeTransfers, boolean includeBankTax,
	                                                   Pageable pageable) {

		return repository.searchBackOfficeTransactions(clientId, groupId, likeTerm(search),
				includeTransfers, includeBankTax, pageable);
	}

	@Override
	@Transactional(readOnly = true)
	public List<Transaction> getOpenBankTaxPayments(String clientId) {

		return repository.findOpenBankTaxPayments(clientId);
	}

	/** Null for "no search"; otherwise the term with LIKE's own wildcards made literal. */
	private static String likeTerm(String search) {

		return StringUtils.hasText(search)
				? search.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
				: null;
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<Transaction> getClientTransaction(String clientId, String transactionId) {

		return repository.findFirstByIdAndClientId(transactionId, clientId);
	}

	@Override
	@Transactional(readOnly = true)
	public Transaction withTelegraphicTransferDetails(Transaction transaction) {

		if (transaction != null && TELEGRAPHIC == transaction.getExtendedType()
				&& transaction.getTelegraphicTransferRequest() == null) {
			telegraphicTransferRequestRepository.findFirstByTransactionId(transaction.getId())
					.ifPresent(transaction::setTelegraphicTransferRequest);
		}
		return transaction;
	}

	@Override
	public int claimForProcessing(String transactionId) {

		// Single atomic UPDATE — the DB row's own lock is the arbiter, so only one cluster node can
		// flip an approved row to PROCESSING. The poller dispatches only when this returns 1.
		return repository.claimForProcessing(transactionId);
	}

	// NOT_SUPPORTED — the job and standing-order dispatch paths call this cross-bean (through the
	// proxy), so without this they inherit the class-level @Transactional and hold a pooled DB
	// connection across the core-banking Feign call (read-timeout 90s) — a large batch or slow
	// upstream then pins the Hikari pool and times out the whole site. Suspending the transaction
	// releases the connection for the round trip; the put()s below commit in their own short
	// repository transactions, so the PROCESSING claim/record ordering still holds. Matches the
	// interactive processApproval fix. (The interactive path reaches this via self-invocation, so
	// the annotation is a no-op there — it already runs in processApproval's no-transaction scope.)
	@Override
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public Transaction processApprovedTransaction(Transaction transaction) {

		// TELEGRAPHIC never reaches core banking from here — the wire is executed manually
		// by International Banking after their own review. Client approval hands the
		// request to the back-office review queue and stops.
		if (TELEGRAPHIC == transaction.getExtendedType()) {
			transaction.setStatus(AUTH_APPROVED);
			transaction.setProcessed(LocalDateTime.now());
			// TT references follow International Banking's own register (YYMMDD + INNTT + running number),
			// not the generic OB+STAN — minted from a persistent, node-safe counter in its own transaction.
			transaction.setReference(referenceSequenceService.nextTelegraphicTransferReference());
			transaction.setResponseCode(ResponseCodes.TRAN_PENDING_BACK_OFFICE_PROCESSING);
			transaction.setResponseDescription("Request approved and submitted for processing");

			var participantName = participantService.get(transaction.getClientId())
					.map(participant -> participant.getName())
					.orElse(transaction.getSourceAccountName());

			// One atomic unit: the approval path (processApproval) runs with NO wrapping
			// transaction, so without this the AUTH_APPROVED write and the review-open commit
			// separately — a crash between them leaves a wire the client believes is submitted
			// but that never reaches the International Banking queue, and nothing reconciles
			// it. The parked-row rationale behind the split (see processApproval) does not
			// apply here: there is no external call whose outcome must survive a rollback.
			final var approvedTelegraphicTransfer = transaction;
			transactionTemplate.executeWithoutResult(status -> {
				put(approvedTelegraphicTransfer);
				reviewService.openReview(ReviewResourceType.TELEGRAPHIC_TRANSFER, approvedTelegraphicTransfer.getId(),
						approvedTelegraphicTransfer.getClientId(), participantName, approvedTelegraphicTransfer.getReference());
			});

			// After the commit — an email failure must never roll back the queued review.
			notifyBackOfficeOfTelegraphicTransfer(withTelegraphicTransferDetails(transaction), participantName);
			return transaction;
		}

		// Domestic tax is re-checked at dispatch, not only at capture: a payment waiting on a BASIC or
		// EXTENDED corporate's approvers can outlive a change to the registration (D3), and it must then
		// fail here rather than pay from a de-nominated account or to a TIN that is no longer the
		// company's. The account is re-read by NUMBER — sourceAccountId is transient and gone by now.
		// Refused BEFORE the PROCESSING claim, and settled through the same three calls the dispatch's
		// finally makes, so the refusal is audited (TRANSACTION_FAILED) exactly like any failed dispatch.
		if (ClientFeature.ZIMRA_DOMESTIC_TAX == featureGate(transaction)) {
			var participant = participantService.get(transaction.getClientId()).orElse(null);
			var account = accountService.getClientAccountByNumber(transaction.getClientId(),
					transaction.getSourceAccount()).orElse(null);
			var refusal = zimraDomesticTaxRefusal(participant, account, transaction.getBeneficiaryAccount());
			if (refusal != null) {
				log.warn("ZIMRA domestic tax {} refused at dispatch: {}", transaction.getId(), refusal);
				transaction.setStatus(TranStatus.ERROR);
				transaction.setResponseCode(ResponseCodes.TRAN_PROCESSING_ERROR);
				transaction.setResponseDescription(refusal);
				transaction.setProcessed(LocalDateTime.now());
				syncVersion(transaction, put(transaction));
				recordTransactionOutcome(transaction);
				return transaction;
			}
		}

		// Resolve the outgoing reference ONCE, up front — getReference() mints a FRESH STAN on every
		// call, so it must not be re-derived later. ZIPIT settles asynchronously and the reconciliation
		// poller enquires zimswitch by this exact value (zimswitch persists our reference verbatim and
		// matches its ENQUIRY on it). The dispatch below only writes the reference back on the SUCCESS
		// path, so a Feign timeout — the very case the poller exists for — would otherwise strand the row
		// with a null reference and it could never be settled. Persist it before we dispatch.
		// A basket's children may reuse the shared bulk-debit reference only when NO leg is deduplicated
		// downstream on the reference we send — the types in BULK_SHARED_REFERENCE_TYPES (INTERNAL and the two
		// in-InnBucks wallet crossings, safe while Veengu validateDuplicates is off). Anything leaving us for
		// ANOTHER bank (RTGS, ZIPIT) must carry its OWN reference: those downstreams dedup unconditionally, so
		// a shared reference makes every child after the first look like a retry of the first and only ONE
		// beneficiary in the whole basket is ever paid. The basket debit is still carried with each child — as
		// debitReference on our row, and as additionalUpstreamReference on a ZIPIT send (below) — so the entry
		// and its funding are never disconnected.
		final String outgoingReference =
				(DebitMode.BULK == transaction.getDebitMode() && Objects.nonNull(transaction.getBatchId())
						&& BULK_SHARED_REFERENCE_TYPES.contains(transaction.getExtendedType()))
						? transaction.getDebitReference()
						: getReference(transaction);

		// Record the outgoing reference on our row BEFORE we dispatch, for EVERY type — not only ZIPIT.
		// The dispatch below writes the reference back only on the return path, so a transport error
		// (Feign timeout / unreachable upstream) that jumps to the catch would otherwise leave the row
		// with the STAN it was minted at initiation — different from the reference we actually sent. For
		// an INTERNAL basket child that strands the ERRORed entry without the shared bulk-debit reference
		// its settled siblings carry, breaking recon's tie back to the single debit. This changes only
		// WHEN our own row records the value, not what we send upstream (tranRequest already carries
		// outgoingReference), so it adds no new duplicate-detection risk.
		transaction.setReference(outgoingReference);

		// CLAIM — the user-approval path (processApproval) runs WITHOUT a wrapping
		// transaction, so this put commits PROCESSING before the core-banking call:
		// the row is visibly in-flight, the approval/cancellation eligibility gates
		// shut, and a crash mid-call PARKS the row in PROCESSING for back office to
		// reconcile instead of erasing all evidence of a transfer that may have
		// happened. Job and standing-order callers arrive inside their own
		// transaction — for them this is just a normal status write.
		transaction.setStatus(TranStatus.PROCESSING);
		final Transaction tran = put(transaction);

		// True only while the upstream's answer is being awaited. What goes wrong before the request is handed
		// over cannot have moved money, and what goes wrong once the answer is in is not an unanswered request.
		boolean awaitingAnswer = false;
		try {
			var tranRequest = dispatchRequest(tran, outgoingReference);

			if (ZIPIT == tran.getExtendedType()) {
				// Fields zimswitch-integration reads to build BOTH legs of the ZIPIT send:
				//  • debit leg  — sourceAccount + RECEIVER_BANK_NAME (used in the debit narration).
				//  • credit leg — destinationAccount (already set), destinationInstitution = bank BIN,
				//                 narration, and the SENDER identity: msisdn (→ senderPan/senderMobile)
				//                 plus SENDER_FIRSTNAME/SENDER_LASTNAME KYC tags.
				// The bank select stores the bin as beneficiaryBankId.
				tranRequest.setDestinationInstitution(tran.getBeneficiaryBankId());

				// A BULK child's funds are ALREADY in the ZimSwitch suspense — the basket was debited once,
				// up front (processPendingBulkDebitBatches). Tell zimswitch to skip its own debit leg and
				// credit only, or the customer pays twice. upstreamReference is the child's own STAN and is
				// what zimswitch dedups preApproved sends on (it lands in zimswitch's debitReference);
				// additionalUpstreamReference carries the basket debit so the two can be tied together in
				// reconciliation. INDIVIDUAL children stay preApproved=false — zimswitch owns both legs.
				if (DebitMode.BULK == tran.getDebitMode() && Objects.nonNull(tran.getBatchId())) {
					tranRequest.setPreApproved(true);
					tranRequest.setUpstreamReference(outgoingReference);
					tranRequest.setAdditionalUpstreamReference(tran.getDebitReference());
				}

				if (StringUtils.hasText(tran.getBeneficiaryBankName())) {
					tranRequest.getAdditionalData().put(RECEIVER_BANK_NAME, tran.getBeneficiaryBankName());
				}
				// Sender identity from the initiating user (a real person with a mobile + name — the
				// authorising KYC subject). NOTE (V3, product + zimswitch, RESIDUAL): zimswitch derives
				// senderPan = "606423"+msisdn — the InnBucks WALLET BIN — and assumes an individual
				// first/last/national-id. A corporate/bank sender does not map cleanly, so zimswitch will
				// need a bank-source variant of getZipitSendRequest; OB holds no national ID. This wires
				// the best-available data so the individual path is functional end-to-end.
				userService.get(tran.getInitiatedBy()).ifPresent(initiator -> {
					if (StringUtils.hasText(initiator.getMsisdn())) {
						tranRequest.setMsisdn(initiator.getMsisdn());
					}
					tranRequest.getAdditionalData().put(SENDER_FIRSTNAME, initiator.getFirstName());
					tranRequest.getAdditionalData().put(SENDER_LASTNAME, initiator.getLastName());
				});
			}

			// Read BEFORE the bank call. This is a database read now (a System Setting with a config
			// fallback), and anything that can throw between the bank's success and the save below lands
			// in the catch that marks the row ERROR — a debited RTGS with a record that says it failed and
			// no MT103 ever queued. Failing here instead means nothing has moved yet.
			var rtgsNotificationsEnabled = RTGS == tran.getExtendedType()
					&& systemSettingService.isRtgsNotificationsEnabled();

			awaitingAnswer = true;
			// A reply with nothing in it is no answer: the upstream received the request, and what it did is
			// not known. Refused here, while the answer is still being awaited, so that it is held like one.
			var tranResponse = Objects.requireNonNull(processRequest(tranRequest, Optional.of(tran)), "no response");
			if (SingleLegOutcome.appliesTo(tran)) {
				// ... and neither is a reply with no response code: the bank was handed the request (see answered)
				answered(tranResponse);
			}
			awaitingAnswer = false;

			// ZIPIT is orchestrated by zimswitch-integration across two legs, so its response
			// code — not a blanket COMPLETED — decides the status (see resolveZipitStatus).
			// Every other transfer type keeps the existing behaviour: success here, and any
			// core-banking failure surfaces as a Feign error handled by the outer catch.
			// A wallet leg whose outcome is unknown is HELD: PROCESSING with the in-progress code written
			// below (that pair IS the hold — WalletLegOutcome.isHeld), not a COMPLETED that the failed-
			// payments file, a standing-order retry or a refund would each read as a failure. The leg codes
			// walletLegHeld reads were recorded on this same instance: processRequest is handed tran itself.
			// A utility payment the provider has not confirmed is held the same way (UtilityPaymentOutcome).
			var utilityHeld = TranType.UTILITY == tran.getType()
					&& UtilityPaymentOutcome.holdsOnDispatch(tranResponse.getResponseCode());
			tran.setStatus(ZIPIT == tran.getExtendedType()
					? resolveZipitStatus(tranResponse.getResponseCode())
					: walletLegHeld(tran, tranResponse) || utilityHeld ? TranStatus.PROCESSING : TranStatus.COMPLETED);
			tran.setProcessed(LocalDateTime.now());
			tran.setReference(tranRequest.getReference());
			if (utilityHeld) {
				// On "still being processed" the aggregator's reference is the DEBIT's, not a receipt — and a
				// utility payment's upstreamReference is shown to the customer as the provider's receipt.
				tran.setDebitReference(tranResponse.getUpstreamReference());
			} else {
				tran.setUpstreamReference(tranResponse.getUpstreamReference());
			}
			if (utilityHeld) {
				// "009" whatever the aggregator said (009 or 096): one stored code is the one held predicate.
				tran.setResponseCode(WalletLegOutcome.IN_PROGRESS_CODE);
				tran.setResponseDescription(WALLET_IN_PROGRESS_DESCRIPTION);
			} else {
				tran.setResponseCode(tranResponse.getResponseCode());
				tran.setResponseDescription(tranResponse.getResponseDescription());
			}

			if (isSuccessful(tranResponse)) {

				if (rtgsNotificationsEnabled) {
					tran.setNotificationStatus(NotificationStatus.PENDING);
				} else {
					tran.setNotificationStatus(NotificationStatus.NOT_REQUIRED);
				}

				sendTransactionConfirmation(tran);
			} else if (refundsRefusedBulkPayout(tran, tranResponse.getResponseCode())) {
				// A batch entry was paid for when its basket was debited, and the bank has now REFUSED to pay it
				// out, with an answer that means it was not paid. Its share is handed back (BulkEntryRefund) —
				// queued here, as the refusal is known, and before the entry's own outcome is saved: a refund row
				// with no outcome yet is harmless, an outcome with no refund is money left in the pool.
				queueBulkEntryRefund(tran, "the bank refused its payout (" + tranResponse.getResponseCode() + ")");
			} else if (ExtendedType.INTERNAL == tran.getExtendedType() && TranStatus.COMPLETED == tran.getStatus()
					&& BulkEntryRefund.fundedFromTheBanksPool(tran)) {
				// ... and refused with nothing queued: the answer is not one listed as "definitely not paid", or
				// entries are not refunded one by one at all. After such an answer the payout may still have
				// been made — but its share is out of the customer's account all the same, so it is said, as
				// something to check. (Only an INTERNAL entry: a bank-to-wallet entry's credit is the wallet
				// platform's, and giveBackDeclinedBankToWallet has already spoken for it.)
				bulkPayoutRefundIsBackOffices(tran, tranResponse.getResponseCode());
			}

		} catch (Exception e) {
			log.error("Error occurred processing request", e);
			// PROCESSING is reserved for a send that MAY HAVE REACHED zimswitch (a read timeout): only
			// zimswitch can put a ZIPIT in flight, and money may already have moved, so the reconciliation
			// job settles it by ENQUIRY. NEVER blind-retry (a resend duplicates to 094).
			// A failure that never left this service (no zimswitch instance, unknown host, refused) is an
			// ordinary transport error like any other transfer type's, and takes the same path below —
			// nothing is in flight, so parking it PROCESSING would show the customer a payment "awaiting
			// settlement" that was never sent, and hand the poller a reference zimswitch never heard of.
			if (ZIPIT == tran.getExtendedType() && WalletLegOutcome.mayHaveLeft(e)) {
				tran.setStatus(TranStatus.PROCESSING);
				// The same wording zimswitch itself returns with "009", so a send we lost the reply to and
				// one it explicitly told us is in flight read identically — they are the same situation.
				tran.setResponseDescription("Request is still being processed");
			} else if (TranType.UTILITY == tran.getType() && WalletLegOutcome.mayHaveLeft(e)) {
				// The aggregator may have debited the customer and paid the provider: held for its status
				// enquiry, never re-posted. An enquiry about a payment it never received answers 025 and
				// fails it then.
				tran.setStatus(TranStatus.PROCESSING);
				tran.setResponseCode(WalletLegOutcome.IN_PROGRESS_CODE);
				tran.setResponseDescription(WALLET_IN_PROGRESS_DESCRIPTION);
			} else if (awaitingAnswer && holdsUnansweredTransfers() && SingleLegOutcome.appliesTo(tran)
					&& SingleLegOutcome.mayHaveExecuted(e)) {
				// An internal, own-account or RTGS transfer is ONE request, and it may have been carried out:
				// the bank (or the wallet platform) was handed it and never answered. Nothing here can ask what
				// became of it, and sending it again is a second payment, so it is held for back office
				// (SingleLegOutcome) — never called failed, which is what invites the customer, a batch
				// re-upload or a standing-order retry to pay again.
				log.warn("Transfer {} ({}) held: no answer to a request that may have executed", tran.getId(),
						tran.getReference());
				tran.setStatus(TranStatus.PROCESSING);
				tran.setResponseCode(WalletLegOutcome.IN_PROGRESS_CODE);
				tran.setResponseDescription(WALLET_IN_PROGRESS_DESCRIPTION);
			} else {
				tran.setStatus(TranStatus.ERROR);
				tran.setResponseCode(ResponseCodes.TRAN_PROCESSING_ERROR);
				tran.setResponseDescription(TRANSFER_FAILED_DESCRIPTION);
			}
		} finally {
			tran.setProcessed(LocalDateTime.now());
			syncVersion(tran, put(tran));
			// Every dispatch — success, failure or parked — funnels through here, so this is the single
			// place a transfer's outcome is recorded, rather than one publish per branch above.
			recordTransactionOutcome(tran);
		}

		return tran;
	}

	/**
	 * The request a transfer is dispatched with, before any rail-specific additions. Shared with the resumed
	 * bank credit of a held wallet-to-bank (creditHeldWalletToBank), so that credit carries exactly the
	 * fields the original dispatch would have sent.
	 */
	private TransactionDto dispatchRequest(Transaction tran, String reference) {

		var tranRequest = TransactionDto.builder()
				.currency(tran.getCurrency())
				.amount(TransactionUtil.getAmountInMinorCurrency(tran.getAmount()))
				.sourceAccount(tran.getSourceAccount())
				.sourceAccountBranch(tran.getSourceAccountBranch())
				.destinationAccountBranch(tran.getBeneficiaryAccountBranch())
				.destinationAccount(tran.getBeneficiaryAccount())
				.messageType(MessageType.REQUEST)
				.paymentType(PaymentTypeDto.ACCOUNT)
				.reference(reference)
				.narration(tran.getNarration())
				.transactionType(TransactionTypeDto.valueOf(tran.getType().name()))
				.extendedType(ExtendedTypeDto.valueOf(tran.getExtendedType().name()))
				.additionalData(new HashMap<>())
				.build();

		if (tran.isImttWaived()) {
			tranRequest.getAdditionalData().put(IMTT_WAIVED, "TRUE");
			if (StringUtils.hasText(tran.getImttWaiverReason())) {
				tranRequest.getAdditionalData().put(IMTT_WAIVER_REASON, tran.getImttWaiverReason().trim());
			}
		}

		if (tran.isBeneficiaryDetailsOnStatement()) {
			tranRequest.setNarration(String.format("%s - %s", tran.getNarration(), tran.getBeneficiaryName()));
		}

		if (TranType.UTILITY == tran.getType()) {
			tranRequest.setMsisdn(tran.getBeneficiaryAccount());
			tranRequest.setDestinationAccount(tran.getBeneficiaryAccount());
			tranRequest.setProvider(tran.getProvider());
			tranRequest.setProviderProduct(tran.getProviderProduct());
			tranRequest.setPreApproved(false);
		}
		return tranRequest;
	}

	/**
	 * Sends the customer payment-confirmation email (initiator TO, participating approvers CC) with
	 * the PDF receipt attached, for a COMPLETED non-batch transaction. Extracted so BOTH the
	 * synchronous approval path and the ZIPIT reconciliation job settle with an identical receipt.
	 * Runs in its own template transaction because action.getActionEvents() is LAZY and the
	 * user-approval path has no wrapping transaction; safe with no security context (job-driven),
	 * where the initiator — not the acting user — is the recipient. Notification failures are
	 * swallowed so they never affect the transaction status. No-op for batch children.
	 */
	private void sendTransactionConfirmation(Transaction tran) {
		if (StringUtils.hasText(tran.getBatchId())) {
			return;
		}
		try {
			transactionTemplate.executeWithoutResult(status -> {
				var current = WebUtil.getCurrentUser();
				var initiator = userService.get(tran.getInitiatedBy());
				var toEmail = initiator.map(User::getEmail)
						.orElseGet(() -> current != null ? current.getEmail() : null);
				if (!StringUtils.hasText(toEmail)) {
					log.warn("No recipient resolved for transaction {} confirmation; skipping send",
							tran.getId());
					return;
				}

				// The payer is the transaction's client. The acting user's participant is not: on a back-office
				// hand settle it is the bank, and on a job thread there is none.
				var subject = String.format(
						"Online Banking Payment Confirmation - Reference: %s | %s",
						tran.getReference(), orExisting(clientName(tran.getClientId()), WebUtil.getParticipantName()));
				var attachmentName = String.format("Payment-Confirmation-%s.pdf", LocalDateTime.now());
				var attachmentData = fileExportService.generateTransactionConfirmation(tran);
				var notificationContent = getTranEmailNotification(tran.getInitiatorName());

				// CC the acting approver (when on-session and one of the client's own) + all approvers who
				// participated. A back-office officer settling it by hand is not copied on the customer's receipt.
				var ccEmails = new java.util.LinkedHashSet<String>();
				if (current != null && Objects.equals(current.getParticipantId(), tran.getClientId())) {
					ccEmails.add(current.getEmail());
				}
				actionService.getActionByResource(tran.getId(), tran.getClientId())
						.ifPresent(action -> {
							// Batch-fetch the approvers in one query instead of a userService.get()
							// per event (N+1 over the action's events).
							var approverIds = action.getActionEvents().stream()
									.map(QueuedActionEvent::getCreatedBy)
									.filter(StringUtils::hasText)
									.distinct().toList();
							userService.getByIds(approverIds)
									.forEach(approver -> ccEmails.add(approver.getEmail()));
						});
				ccEmails.remove(toEmail);

				notificationService.sendEmail(new String[]{toEmail},
						ccEmails.toArray(new String[0]), new String[]{},
						subject, notificationContent, attachmentData, attachmentName);
			});
		} catch (Exception e) {
			log.error("Failed to send payment confirmation for transaction {}", tran.getId(), e);
		}
	}

	/**
	 * Maps a ZIPIT send response code (from zimswitch-integration) to the local transaction
	 * status. zimswitch owns both legs and all reversals, so only a definitive outcome is
	 * terminal here: {@code 000} settled → COMPLETED, {@code 006} definitive failure (zimswitch
	 * reverses its own debit) → ERROR. Everything else — {@code 009} still processing,
	 * {@code 096} system error, {@code 094} duplicate reference, or any unknown code — stays
	 * PROCESSING for the reconciliation job to settle via ENQUIRY. NEVER mark an unknown ZIPIT
	 * outcome terminal: the customer's money may already have moved.
	 */
	/**
	 * The switch answered — so the transfer is FINISHED, and its response code says whether the money moved.
	 *
	 * <p>COMPLETED means "finished", NOT "paid": every other rail already lands a declined payment as
	 * COMPLETED with a non-"000" code, which the UI paints red as "TRAN FAILED" and the audit trail records
	 * as a FAILURE (both read the CODE, never the status alone). ZIPIT used to map a decline to ERROR
	 * instead, so the same event — the bank said no — showed as "ERROR" on a ZIPIT and "TRAN FAILED" on an
	 * internal transfer, in the same list.
	 *
	 * <p>ERROR is reserved for when an error actually HAPPENED and no verdict exists: we could not reach
	 * zimswitch, the call threw, or the switch has no record of the send. A decline is not an error — it is
	 * an answer, and we have it.
	 */
	private TranStatus resolveZipitStatus(String responseCode) {
		// Genuinely AMBIGUOUS outcomes stay PROCESSING for the reconciliation job to settle via ENQUIRY:
		// 009 still processing, 096 system error, 094 duplicate reference, or a missing code. The money may
		// have moved and only zimswitch can say.
		if (!StringUtils.hasText(responseCode)
				|| "009".equals(responseCode)
				|| "096".equals(responseCode)
				|| "094".equals(responseCode)) {
			return TranStatus.PROCESSING;
		}
		// 000 paid, and every other code — 006 declined, 051 insufficient funds, 114 invalid account — is a
		// definitive answer from the switch. Terminal either way; the code carries which.
		return TranStatus.COMPLETED;
	}

	/**
	 * Carries put()'s bumped @Version back onto the instance the caller keeps using.
	 * Outside a wrapping transaction (the user-approval path) put() merges DETACHED
	 * instances, so without this every follow-up put() on the same instance fails
	 * optimistic locking. Identity no-op when put() returns the same managed instance
	 * (job / standing-order callers inside a transaction).
	 */
	private void syncVersion(Transaction transaction, Transaction persisted) {
		transaction.setVersion(persisted.getVersion());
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
