package zw.co.innbucks.online.banking.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.web.multipart.MultipartFile;
import zw.co.innbucks.core.exception.ResourceNotFoundException;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.core.util.TransactionUtil;
import zw.co.innbucks.core.util.Util;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.CashInstructionCsvLine;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.RecipientList;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.RequestType;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.ServiceRequest;
import zw.co.innbucks.online.banking.domain.model.ServiceRequestBatch;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.repository.ServiceRequestBatchRepository;
import zw.co.innbucks.online.banking.repository.ServiceRequestRepository;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.FileExportService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.service.ServiceRequestBatchService;
import zw.co.innbucks.online.banking.util.CsvUploadErrors;
import zw.co.innbucks.online.banking.util.ResponseCodes;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import static zw.co.innbucks.online.banking.util.ServiceUtils.getServiceRequestBatchApprovalRequiredEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getServiceRequestBatchApprovedEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getServiceRequestBatchRejectedEmailNotification;

/**
 * Batch Cash Requests. Wraps many {@code CASH_INSTRUCTION} child {@link ServiceRequest} rows under a
 * single {@link ServiceRequestBatch} parent, governed by ONE
 * {@code QueuedAction(Action.SERVICE_REQUEST_BATCH)} — so the whole batch takes a single approval and
 * produces a single consolidated notification to the Cash Management team. Modelled on
 * {@link BatchServiceImpl} (upload + approval shape) and {@link ServiceRequestServiceImpl} (cash
 * instruction rules + notifications). Deliberately simpler than batch payments: a cash instruction has
 * no core-banking debit, so there is no bulk-debit, no async dispatch, and no scheduled job — on full
 * approval every child is flipped to COMPLETED synchronously and one email + combined PDF is sent.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ServiceRequestBatchServiceImpl extends AbstractJpaCrudService<ServiceRequestBatch>
		implements ServiceRequestBatchService {

	protected final ServiceRequestBatchRepository repository;
	protected final ServiceRequestRepository      serviceRequestRepository;
	protected final ServiceConfig                 serviceConfig;
	protected final UserService                   userService;
	protected final ActionService                 actionService;
	protected final ClientAccountService          accountService;
	protected final NotificationService           notificationService;
	protected final AuthorizationService          authorizationService;
	protected final FileExportService             fileExportService;
	protected final ApprovalDelegator             approvalDelegator;
	protected final ClientFeatureService          clientFeatureService;
	protected final AuditEventPublisher           auditEventPublisher;
	protected final SystemSettingService          systemSettingService;

	protected static final String AUDIT_RESOURCE_TYPE = "ServiceRequestBatch";

	@Override
	public JpaCrudRepository<ServiceRequestBatch> getRepository() {

		return repository;
	}

	@Override
	@SneakyThrows
	public ActionResponseDto processBatchUpload(MultipartFile batchFile, String reference, String sourceAccountId,
	                                            String feeAccountId, List<String> notificationEmails) {

		// Server-side half of the client feature matrix — hiding the nav is not security, since every
		// client user holds the same ROLE_CLIENT authorities whatever their type.
		if (!clientFeatureService.isEnabled(ClientFeature.CASH_REQUEST_BATCHES, WebUtil.getParticipantId())) {
			log.warn("Cash instruction batch upload blocked — not enabled for clientId: {}, requestedBy: {}",
					WebUtil.getParticipantId(), WebUtil.getUserFullName());
			return error("Cash request batches are not available on this profile");
		}

		if (batchFile == null || batchFile.isEmpty()) {
			return error("Failed to read file, please check the file and try again!");
		}

		if (!"text/csv".equals(batchFile.getContentType()) &&
				(Objects.isNull(batchFile.getOriginalFilename()) ||
						!batchFile.getOriginalFilename().endsWith(".csv"))) {
			return error("Only CSV files are allowed, please check the file and try again!");
		}

		long maxFileSize = 5 * 1024 * 1024; // 5MB
		if (batchFile.getSize() > maxFileSize) {
			return error("File size exceeds the maximum limit (5MB), please check the file and try again!");
		}

		//validate source account — read-only custodial always qualifies; full-access USD (FCA) only
		//while ClientFeature.USD_CASH_REQUESTS is on for the client (same rule as the account picker)
		var sourceOptional = accountService.getClientAccount(WebUtil.getParticipantId(), sourceAccountId);

		if (sourceOptional.isEmpty()) {
			log.warn("Failed to locate linked account with clientId: {} accountId: {}, requestedBy: {}",
					WebUtil.getParticipantId(), sourceAccountId, WebUtil.getUserFullName());
			return error("Failed to locate linked account");
		}

		var sourceAccount = sourceOptional.get();

		if (!accountService.isCashRequestEligible(sourceAccount)) {
			log.warn("Attempt to initiate cash instruction batch with ineligible account blocked for clientId: {} " +
					"accountNumber: {}, requestedBy: {}", WebUtil.getParticipantName(),
					sourceAccount.getAccountNumber(), WebUtil.getUserFullName());
			return error("Cash instructions are not available for the selected account");
		}

		//validate fee account
		var feeOptional = accountService.getClientAccount(WebUtil.getParticipantId(), feeAccountId);

		if (feeOptional.isEmpty()) {
			log.warn("Failed to locate linked fee account with clientId: {} accountId: {}, requestedBy: {}",
					WebUtil.getParticipantName(), feeAccountId, WebUtil.getUserFullName());
			return error("Failed to locate linked fee account");
		}

		var feeAccount = feeOptional.get();

		//parse CSV
		List<CashInstructionCsvLine> entries;
		try {
			entries = Util.readCsv(CashInstructionCsvLine.class, batchFile.getInputStream(), true);
		} catch (IOException e) {
			// A bad cell in the client's file is a user error, not a system fault — name the row so
			// they can fix it; keep the stack trace for the failures that ARE ours.
			var rowError = CsvUploadErrors.describe(e);
			if (rowError.isPresent()) {
				log.warn("Rejected cash instruction batch upload: {}", rowError.get());
				return error(rowError.get());
			}
			log.error("Error processing cash instruction batch upload", e);
			return error("The uploaded file format is not recognized. Please download the correct template from " +
					"'How it works' and try again.");
		}

		if (CollectionUtils.isEmpty(entries)) {
			return error("No cash instruction in uploaded file!");
		}

		// Keep only rows that carry the required fields. Mirrors the batch-payments guard — without it a
		// file of all-invalid rows would create an empty batch that looks successful to the user.
		var validEntries = entries.stream().filter(CashInstructionCsvLine::isValidRequest).toList();

		if (validEntries.isEmpty()) {
			return error("The uploaded file format is not recognized. Please download the correct template from " +
					"'How it works' and try again.");
		}

		var batch = ServiceRequestBatch.builder()
				.reference(reference)
				.status(TranStatus.INITIATED)
				.clientId(WebUtil.getParticipantId())
				.groupId(WebUtil.getGroupId())
				.initiatedBy(WebUtil.getUserId())
				.initiatorName(WebUtil.getUserFullName())
				.sourceAccount(sourceAccount.getAccountNumber())
				.sourceAccountName(sourceAccount.getName())
				.feeAccount(feeAccount.getAccountNumber())
				.currency(sourceAccount.getCurrency())
				.fileName(batchFile.getOriginalFilename())
				.notificationEmails(notificationEmails != null ? notificationEmails : new ArrayList<>())
				.approvedBy(new ArrayList<>())
				.rejectedBy(new ArrayList<>())
				.entries(validEntries)
				.build();

		batch = this.post(batch);

		//create the child cash instructions — NO per-child QueuedAction; the parent governs them all
		var children = new ArrayList<ServiceRequest>();
		for (var line : validEntries) {
			children.add(ServiceRequest.builder()
					.type(RequestType.CASH_INSTRUCTION)
					.status(TranStatus.INITIATED)
					.batchId(batch.getId())
					.clientId(batch.getClientId())
					.sourceAccount(batch.getSourceAccount())
					.feeAccount(batch.getFeeAccount())
					.currency(batch.getCurrency())
					.amount(line.getAmount())
					.narration(line.getNarration())
					.details(line.getDetails())
					.reference(TransactionUtil.getStan())
					.initiatedBy(batch.getInitiatedBy())
					.initiatorName(batch.getInitiatorName())
					.approvedBy(new ArrayList<>())
					.rejectedBy(new ArrayList<>())
					.notificationEmails(new ArrayList<>())
					.build());
		}
		serviceRequestRepository.saveAll(children);

		//one queued action governs the whole batch
		var queuedAction = QueuedAction.builder()
				.resourceId(batch.getId())
				.status(ActionStatus.PENDING)
				.createdBy(WebUtil.getUserId())
				.action(Action.SERVICE_REQUEST_BATCH)
				.clientId(batch.getClientId())
				.build();

		// TIERED tier determination uses the basket total, not per-line amounts — a basket routes to the
		// aggregate tier (mirrors batch payments).
		BigDecimal basketTotal = sumEntryAmounts(validEntries);
		var actionResponse = authorizationService.initiateAction(queuedAction, basketTotal, batch.getCurrency());

		if (!"00".equalsIgnoreCase(actionResponse.getResponseCode())) {
			batch.setStatus(TranStatus.ERROR);
			batch.setResponseCode(actionResponse.getResponseCode());
			batch.setResponseDescription(actionResponse.getResponseDescription());
			put(batch);
			// A basket that could not be queued still ENTERED the system — record the refusal, or the only
			// trace of a rejected CSV of cash instructions is an ERROR row nobody is looking at.
			auditEventPublisher.publishFailure(AuditAction.SERVICE_REQUEST_BATCH_UPLOADED,
					actionResponse.getResponseDescription(), batchDetails(batch));
			return actionResponse;
		}

		// The basket is in the system and awaiting approval. Approvals are audited centrally in
		// ApprovalDelegator; the UPLOAD is ours to record, and without it a CSV of cash instructions
		// enters the bank leaving no trace of who put it there.
		auditEventPublisher.publishSuccess(AuditAction.SERVICE_REQUEST_BATCH_UPLOADED, AUDIT_RESOURCE_TYPE,
				batch.getId(), batchDetails(batch));

		//notify the client's transaction approvers — one "batch approval needed" email
		var approvers = userService.getClientUsersByPermission(batch.getClientId(),
				SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);

		if (!CollectionUtils.isEmpty(approvers)) {
			var approverEmails = approvers.stream().map(User::getEmail).toArray(String[]::new);
			var notificationContent = getServiceRequestBatchApprovalRequiredEmailNotification(batch, basketTotal,
					validEntries.size(), WebUtil.getParticipantName());
			var subject = String.format("Batch Cash Requests Approval Needed | %s [%s]",
					WebUtil.getParticipantName(), batch.getReference());
			notificationService.sendEmail(approverEmails, subject, notificationContent, true);
		}

		return ActionResponseDto.builder()
				.responseCode(ResponseCodes.SUCCESS)
				.responseDescription("Batch has been successfully submitted")
				.resourceId(batch.getId())
				.build();
	}

	@Override
	@SneakyThrows
	public ActionResponseDto initiateApproval(String batchId) {

		var batchOptional = repository.findFirstByIdAndClientId(batchId, WebUtil.getParticipantId());

		if (batchOptional.isEmpty()) {
			log.warn("Failed to locate batch with id: {} for clientId: {}, requestedBy: {}",
					batchId, WebUtil.getParticipantId(), WebUtil.getUserFullName());
			return error("Failed to locate linked batch");
		}

		var batch = batchOptional.get();

		if (TranStatus.INITIATED != batch.getStatus() && TranStatus.PARTIALLY_APPROVED != batch.getStatus()) {
			throw new ValidationException("The batch is no longer eligible for approval");
		}

		var queuedActionOptional = actionService.getActionByResource(batch.getId(), WebUtil.getParticipantId());

		if (queuedActionOptional.isEmpty()) {
			log.warn("Failed to locate linked action for batchId: {} linked to clientId: {}, requestedBy: {}",
					batch.getId(), WebUtil.getParticipantId(), WebUtil.getUserFullName());
			return error("Failed to locate linked approval action");
		}

		return authorizationService.initiateActionApproval(queuedActionOptional.get());
	}

	@Override
	@SneakyThrows
	public ServiceRequestBatch cancelRequest(String batchId) {

		var batch = getAndValidateClientBatch(WebUtil.getParticipantId(), batchId);

		if (TranStatus.INITIATED != batch.getStatus() && TranStatus.PARTIALLY_APPROVED != batch.getStatus()) {
			throw new ValidationException("The batch is no longer eligible for cancellation");
		}

		batch.setStatus(TranStatus.CANCELLED);
		batch.setResponseCode(ResponseCodes.REJECTED);
		batch.setResponseDescription("Request cancelled by initiator");

		//bulk-cancel children so stale approvals can't fire on them
		serviceRequestRepository.cancelByBatchId(batchId);

		//invalidate queued action to prevent stale approvals
		actionService.getActionByResource(batchId, WebUtil.getParticipantId())
				.ifPresent(action -> {
					action.setStatus(ActionStatus.CANCELLED);
					actionService.put(action);
				});

		var cancelled = put(batch);

		auditEventPublisher.publishSuccess(AuditAction.SERVICE_REQUEST_CANCELLED, AUDIT_RESOURCE_TYPE,
				cancelled.getId(), batchDetails(cancelled));

		return cancelled;
	}

	/**
	 * Business context for an audit record about a basket. Entry COUNT and total, never the entries
	 * themselves — the question a reader asks is "what went in, and for how much", and the per-line
	 * narrations are already on the children.
	 */
	protected Map<String, Object> batchDetails(ServiceRequestBatch batch) {

		var details = new HashMap<String, Object>();
		details.put("reference", batch.getReference());
		details.put("fileName", batch.getFileName());
		details.put("entryCount", batch.getEntries() != null ? batch.getEntries().size() : 0);
		details.put("totalAmount", batch.getEntries() != null ? sumEntryAmounts(batch.getEntries()) : null);
		details.put("currency", batch.getCurrency());
		details.put("sourceAccount", batch.getSourceAccount());
		details.put("status", batch.getStatus());
		return details;
	}

	@Override
	public ActionResponseDto processApproval(ActionApprovalRequest request) {
		return approvalDelegator.process(request, new ApprovalFlowHooks());
	}

	/** Variance points for {@link ApprovalDelegator} — the flow order lives there. */
	private final class ApprovalFlowHooks implements ApprovalDelegator.Hooks<ServiceRequestBatch, ActionResponseDto> {

		@Override
		public Optional<QueuedAction> resolveAction(ActionApprovalRequest request) {
			return approvalDelegator.resolveParticipantScopedAction(request);
		}

		@Override
		public Optional<ServiceRequestBatch> loadResource(QueuedAction action, ActionApprovalRequest request) {
			// Re-scope the load by the action's own clientId (not just the id) so a batch can only ever be
			// resolved for its own client's action. The action is already clientId-scoped at resolution,
			// but this defensively refuses a mismatched action↔batch pairing from any data-integrity slip,
			// matching TransactionServiceImpl's approval load.
			return repository.findFirstByIdAndClientId(action.getResourceId(), action.getClientId());
		}

		@Override
		public boolean isEligible(ServiceRequestBatch batch) {
			return batch.getStatus() == TranStatus.INITIATED
					|| batch.getStatus() == TranStatus.PARTIALLY_APPROVED;
		}

		@Override
		public ActionResponseDto actionNotFound(ActionApprovalRequest request) {
			log.warn("Failed to locate linked action for resourceId: {} linked to clientId: {}, requestedBy: {}",
					request.getResourceId(), WebUtil.getParticipantId(), WebUtil.getUserFullName());
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.NOT_FOUND)
					.responseDescription("Failed to locate linked request")
					.build();
		}

		@Override
		public ActionResponseDto resourceNotFound(QueuedAction action) {
			log.warn("Failed to locate batch with id: {} for clientId: {}, requestedBy: {}",
					action.getResourceId(), WebUtil.getParticipantId(), WebUtil.getUserFullName());
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Failed to locate linked batch")
					.build();
		}

		@Override
		public ActionResponseDto notEligible(ServiceRequestBatch batch) {
			log.warn("Attempted approval on batch {} in non-approvable status {}", batch.getId(), batch.getStatus());
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Batch is no longer eligible for approval")
					.build();
		}

		@Override
		public ActionResponseDto approved(ServiceRequestBatch batch, ActionApprovalRequest request,
		                                  ActionResponseDto authResponse) {
			batch.setApprovedBy(WebUtil.prependCurrentUser(batch.getApprovedBy()));
			batch.setStatus(TranStatus.COMPLETED);
			batch.setResponseCode(ResponseCodes.SUCCESS);
			batch.setResponseDescription("Batch has been approved and submitted for processing");
			put(batch);

			//flip every child cash instruction to COMPLETED in one statement
			serviceRequestRepository.approveByBatchId(batch.getId(), batch.getApprovedBy(), TranStatus.COMPLETED);

			//one consolidated email + combined PDF to Cash Management
			sendApprovalNotifications(batch);
			return authResponse;
		}

		@Override
		public ActionResponseDto partiallyApproved(ServiceRequestBatch batch, ActionResponseDto authResponse) {
			batch.setApprovedBy(WebUtil.prependCurrentUser(batch.getApprovedBy()));
			batch.setStatus(TranStatus.PARTIALLY_APPROVED);
			batch.setResponseCode(authResponse.getResponseCode());
			batch.setResponseDescription("Batch partially approved and pending final authorization");
			put(batch);
			return authResponse;
		}

		@Override
		public ActionResponseDto rejected(ServiceRequestBatch batch, ActionApprovalRequest request,
		                                  ActionResponseDto authResponse) {
			batch.setRejectedBy(WebUtil.prependCurrentUser(batch.getRejectedBy()));
			batch.setStatus(TranStatus.REJECTED);
			batch.setRejectedReason(request.getMessage());
			batch.setResponseCode(authResponse.getResponseCode());
			batch.setResponseDescription(authResponse.getResponseDescription());
			put(batch);

			//bulk-reject children
			serviceRequestRepository.rejectByBatchId(batch.getId(), batch.getRejectedBy(), request.getMessage());

			//notify the initiator once
			var initiatorOptional = userService.get(batch.getInitiatedBy());
			if (initiatorOptional.isPresent() && initiatorOptional.get().getEmail() != null) {
				var notificationContent = getServiceRequestBatchRejectedEmailNotification(batch);
				var subject = String.format("Your Batch Cash Requests Has Been Rejected on Online Banking | %s [%s]",
						WebUtil.getParticipantName(), batch.getReference());
				notificationService.sendEmail(new String[]{initiatorOptional.get().getEmail()}, subject,
						notificationContent, true);
			}

			return authResponse;
		}

		@Override
		public ActionResponseDto unhandled(ActionResponseDto authResponse) {
			return authResponse;
		}
	}

	@Override
	public Page<ServiceRequestBatch> getClientBatches(String clientId, Pageable pageable) {

		return repository.findAllByClientId(clientId, pageable);
	}

	@Override
	public Page<ServiceRequestBatch> searchClientBatches(String clientId, String search, Pageable pageable) {

		return repository.findAllByClientIdAndReferenceContainingIgnoreCase(clientId, search, pageable);
	}

	@Override
	public Page<ServiceRequest> getBatchInstructions(String clientId, String batchId, Pageable pageable) {

		return serviceRequestRepository.findAllByClientIdAndBatchId(clientId, batchId, pageable);
	}

	@Override
	public List<ServiceRequest> listBatchInstructions(String batchId) {

		return serviceRequestRepository.findAllByBatchIdOrderByCreatedAsc(batchId);
	}

	@Override
	public Optional<ServiceRequestBatch> getClientBatch(String clientId, String batchId) {

		return repository.findFirstByIdAndClientId(batchId, clientId);
	}

	@SneakyThrows
	private ServiceRequestBatch getAndValidateClientBatch(String clientId, String batchId) {

		var batchOptional = repository.findFirstByIdAndClientId(batchId, clientId);

		if (batchOptional.isEmpty()) {
			log.warn("Failed to locate batch with id: {} for clientId: {}, requestedBy: {}",
					batchId, clientId, WebUtil.getUserFullName());
			throw new ResourceNotFoundException("Failed to locate linked batch");
		}

		return batchOptional.get();
	}

	private void sendApprovalNotifications(ServiceRequestBatch batch) {

		var instructions = serviceRequestRepository.findAllByBatchIdOrderByCreatedAsc(batch.getId());

		var notificationContent = getServiceRequestBatchApprovedEmailNotification(batch, instructions);
		var subject = String.format("Batch Cash Requests Approved | %s [%s]",
				WebUtil.getParticipantName(), batch.getReference());

		//combined POP attachment listing every instruction
		var attachmentData = fileExportService.generateServiceRequestBatchConfirmation(batch.getClientId(),
				batch.getId());
		var attachmentName = String.format("Batch-Cash-Requests-Confirmation-%s.pdf", LocalDateTime.now());

		var configured = systemSettingService.getRecipients(RecipientList.SERVICE_REQUEST_NOTIFICATION);
		List<String> recipients = new ArrayList<>(configured.to());
		List<String> ccRecipients = new ArrayList<>(configured.cc());

		//optional custom recipients carried on the batch (whole-batch cc)
		if (batch.getNotificationEmails() != null) {
			ccRecipients.addAll(batch.getNotificationEmails());
		}

		//notify initiator
		userService.get(batch.getInitiatedBy()).ifPresent(user -> {
			if (user.getEmail() != null) {
				ccRecipients.add(user.getEmail());
			}
		});

		if (!recipients.isEmpty()) {
			notificationService.sendEmail(recipients.toArray(String[]::new), ccRecipients.toArray(String[]::new),
					new String[]{}, subject, notificationContent, attachmentData, attachmentName);
		} else if (!ccRecipients.isEmpty()) {
			//if no primary recipients configured, send to cc recipients as primary
			notificationService.sendEmail(ccRecipients.toArray(String[]::new), new String[]{}, new String[]{},
					subject, notificationContent, attachmentData, attachmentName);
		}

		log.info("Sent consolidated approval notification for cash requests batch: {} ({} instructions) to {} recipients",
				batch.getReference(), instructions.size(), recipients.size() + ccRecipients.size());
	}

	// Sum the parsed CSV entries for the basket total — TIERED tier determination uses this sum, not
	// the individual entry amounts.
	private static BigDecimal sumEntryAmounts(List<CashInstructionCsvLine> entries) {
		BigDecimal total = BigDecimal.ZERO;
		for (var entry : entries) {
			if (entry.getAmount() != null) total = total.add(entry.getAmount());
		}
		return total;
	}

	private static ActionResponseDto error(String message) {
		return ActionResponseDto.builder()
				.responseCode(ResponseCodes.INVALID_REQUEST)
				.responseDescription(message)
				.build();
	}
}
