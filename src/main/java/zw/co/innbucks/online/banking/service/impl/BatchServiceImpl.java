package zw.co.innbucks.online.banking.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import zw.co.innbucks.core.exception.ResourceNotFoundException;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.core.util.Util;
import zw.co.innbucks.online.banking.domain.dto.AccountBranchDto;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.RtgsCsvLine;
import zw.co.innbucks.online.banking.domain.dto.RtgsCsvLineMultiSource;
import zw.co.innbucks.online.banking.domain.dto.TransferCsvLive;
import zw.co.innbucks.online.banking.domain.dto.TransferCsvLiveMultiSource;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.DebitMode;
import zw.co.innbucks.online.banking.domain.enums.BatchEntryValidationMode;
import zw.co.innbucks.online.banking.domain.enums.BatchType;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.Batch;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.repository.BatchRepository;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.BatchService;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.util.AccountNumbers;
import zw.co.innbucks.online.banking.util.CsvUploadErrors;
import zw.co.innbucks.online.banking.util.ResponseCodes;
import zw.co.innbucks.online.banking.util.WebUtil;
import zw.co.innbucks.core.dto.enums.Currency;

import java.io.IOException;
import java.math.BigDecimal;

import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.ROLE_CLIENT;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getBatchApprovalRequiredEmailNotification;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class BatchServiceImpl extends AbstractJpaCrudService<Batch> implements BatchService {

	protected final BatchRepository        repository;
	protected final ActionService          actionService;
	protected final ClientAccountService   accountService;
	protected final TransactionService     transactionService;
	protected final AuthorizationService   authorizationService;
	protected final SystemSettingService   systemSettingService;
	protected final ApprovalDelegator      approvalDelegator;
	protected final UserService            userService;
	protected final NotificationService    notificationService;
	protected final ServiceConfig          serviceConfig;
	protected final ClientFeatureService   clientFeatureService;
	protected final AuditEventPublisher    auditEventPublisher;

	private static final String AUDIT_RESOURCE_TYPE = "Batch";

	@Override
	public JpaCrudRepository<Batch> getRepository() {

		return repository;
	}

	@Override
	@SneakyThrows
	public ActionResponseDto initiateApproval(String batchId) {

		var batchOptional = getClientBatch(WebUtil.getParticipantId(), batchId);

		if (batchOptional.isEmpty()) {
			log.warn("Failed to locate batch with id: {} for clientId: {}, requestedBy: {}",
					batchId, WebUtil.getParticipantId(), WebUtil.getUserFullName());
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Failed to locate linked batch")
					.build();
		}

		var batch = batchOptional.get();

		//validate batch status
		if (TranStatus.INITIATED != batch.getStatus() && TranStatus.PENDING != batch.getStatus()
				&& TranStatus.PARTIALLY_APPROVED != batch.getStatus()) {
			throw new ValidationException("The batch is no longer eligible for approval");
		}

		var queuedActionOptional = actionService.getActionByResource(batch.getId(), WebUtil.getParticipantId());

		if (queuedActionOptional.isEmpty()) {
			log.warn("Failed to locate linked action for batchId: {} linked to clientId: {}, requestedBy: {}",
					batch.getId(), WebUtil.getParticipantId(), WebUtil.getUserFullName());
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Failed to locate linked request")
					.build();
		}

		return authorizationService.initiateActionApproval(queuedActionOptional.get());
	}

	@Override
	@SneakyThrows
	public Batch cancelBatch(String batchId) {

		var batch = getAndValidateClientBatch(WebUtil.getParticipantId(), batchId);

		//check if status is valid to be canceled
		if (TranStatus.INITIATED != batch.getStatus() && TranStatus.PENDING != batch.getStatus()
				&& TranStatus.PARTIALLY_APPROVED != batch.getStatus()
				&& TranStatus.PENDING_VERIFICATION != batch.getStatus()) {
			throw new ValidationException("The batch is no longer eligible for cancellation");
		}

		batch.setStatus(TranStatus.CANCELLED);
		transactionService.cancelBatchTransactions(batchId);

		//invalidate queued action to prevent stale approvals
		actionService.getActionByResource(batchId, WebUtil.getParticipantId())
				.ifPresent(action -> {
					action.setStatus(ActionStatus.CANCELLED);
					actionService.put(action);
				});

		var cancelled = put(batch);

		var event = AuditEvent.builder()
				.action(AuditAction.BATCH_CANCELLED)
				.result(AuditResult.SUCCESS)
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(batchId)
				.build();
		event.with("reference", batch.getReference());
		event.with("totalAmount", sumBatchEntryAmounts(batch));
		event.with("currency", batch.getCurrency());
		auditEventPublisher.publish(event);

		return cancelled;
	}

	@Override
	public ActionResponseDto processApproval(ActionApprovalRequest request) {
		return approvalDelegator.process(request, new ApprovalFlowHooks());
	}

	/** Variance points for {@link ApprovalDelegator} — the flow order lives there. */
	private final class ApprovalFlowHooks implements ApprovalDelegator.Hooks<Batch, ActionResponseDto> {

		@Override
		public Optional<QueuedAction> resolveAction(ActionApprovalRequest request) {
			return approvalDelegator.resolveParticipantScopedAction(request);
		}

		@Override
		public Optional<Batch> loadResource(QueuedAction action, ActionApprovalRequest request) {
			return get(action.getResourceId());
		}

		@Override
		public boolean isEligible(Batch batch) {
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
					.responseDescription("Failed to locate linked batch payment")
					.build();
		}

		@Override
		public ActionResponseDto notEligible(Batch batch) {
			log.warn("Attempted approval on batch {} in non-approvable status {}", batch.getId(), batch.getStatus());
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Batch payment is no longer eligible for approval")
					.build();
		}

		@Override
		public ActionResponseDto approved(Batch batch, ActionApprovalRequest request, ActionResponseDto authResponse) {
			batch.setApprovedBy(WebUtil.prependCurrentUser(batch.getApprovedBy()));

			//set appropriate status based on debit mode selected
			if (DebitMode.BULK == batch.getDebitMode()) {
				batch.setStatus(TranStatus.PENDING_BULK_DEBIT);
			} else if (DebitMode.INDIVIDUAL == batch.getDebitMode()) {
				batch.setStatus(TranStatus.AUTH_APPROVED);
			}

			put(batch);
			transactionService.syncBatchApproval(batch);
			return authResponse;
		}

		@Override
		public ActionResponseDto partiallyApproved(Batch batch, ActionResponseDto authResponse) {
			batch.setApprovedBy(WebUtil.prependCurrentUser(batch.getApprovedBy()));
			// Mark the batch itself partially approved — matches Transaction and the other resource
			// services, so status-based queries/UI don't keep seeing it as INITIATED mid-approval.
			batch.setStatus(TranStatus.PARTIALLY_APPROVED);
			batch.setResponseCode(authResponse.getResponseCode());
			// Viewer-neutral wording — stored and shown to every viewer, not just the approver
			// who acted ("from another user" misleads the final approver). Matches Transaction.
			batch.setResponseDescription("Batch partially approved and pending final authorization");
			put(batch);
			return authResponse;
		}

		@Override
		public ActionResponseDto rejected(Batch batch, ActionApprovalRequest request, ActionResponseDto authResponse) {
			batch.setRejectedBy(WebUtil.prependCurrentUser(batch.getRejectedBy()));
			batch.setStatus(TranStatus.REJECTED);
			batch.setRejectedReason(request.getMessage());
			batch.setResponseCode(authResponse.getResponseCode());
			batch.setResponseDescription(authResponse.getResponseDescription());
			put(batch);
			transactionService.syncBatchApproval(batch);
			return authResponse;
		}

		@Override
		public ActionResponseDto unhandled(ActionResponseDto authResponse) {
			return authResponse;
		}
	}

	@Override
	public ActionResponseDto processBatchUpload(MultipartFile batchFile, String batchReference,
	                                            String batchSourceAccountId, String sourceAccountName,
	                                            String sourceAccountBranch,
	                                            BatchType batchType, String batchImttWaiverReason,
	                                            DebitMode debitMode,
	                                            BatchEntryValidationMode batchEntryValidationMode,
	                                            String addBeneficiaryDetailsOnStatement,
	                                            Optional<Currency> currency,
	                                            boolean multiSourceAccount) {

		// Server-side half of the client feature matrix — hiding the nav is not security, since every
		// client user holds the same ROLE_CLIENT authorities whatever their type.
		if (!clientFeatureService.isEnabled(ClientFeature.BATCH_PAYMENTS, WebUtil.getParticipantId())) {
			log.warn("Batch upload blocked — batch payments not enabled for clientId: {}, requestedBy: {}",
					WebUtil.getParticipantId(), WebUtil.getUserFullName());
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Batch payments are not available on this profile")
					.build();
		}

		if (batchFile.isEmpty()) {
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Failed to read file, please check the file and try again!")
					.build();
		}

		if (!"text/csv".equals(batchFile.getContentType()) &&
				(Objects.isNull(batchFile.getOriginalFilename()) ||
						!batchFile.getOriginalFilename().endsWith(".csv"))) {
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Only CSV files are allowed, please check the file and try again!")
					.build();
		}

		long maxFileSize = 5 * 1024 * 1024; // 5MB
		if (batchFile.getSize() > maxFileSize) {
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("File size exceeds the maximum limit (5MB), please check the file and try again!!")
					.build();
		}

		// Role-based account validation (mirrors TransactionServiceImpl pattern)
		String sourceAccountNumber;
		Currency batchCurrency;
		String accountType = "";

		if (WebUtil.hasPermission(String.valueOf(ROLE_CLIENT))) {
			// Client flow: validate by registered account ID
			var accountOptional = accountService.getClientAccount(WebUtil.getParticipantId(), batchSourceAccountId);

			if (accountOptional.isEmpty()) {
				log.warn("Failed to locate linked account with clientId: {} accountId: {}, requestedBy: {}",
						WebUtil.getParticipantId(), batchSourceAccountId, WebUtil.getUserFullName());

				return ActionResponseDto.builder()
						.responseCode(ResponseCodes.INVALID_REQUEST)
						.responseDescription("Failed to locate linked account")
						.build();
			}

			var account = accountOptional.get();
			sourceAccountNumber = account.getAccountNumber();
			batchCurrency = account.getCurrency();
			accountType = account.getAccountType();
		} else {
			// Back office flow: account number and currency passed directly
			if (currency.isEmpty()) {
				return ActionResponseDto.builder()
						.responseCode(ResponseCodes.INVALID_REQUEST)
						.responseDescription("Currency is required for back office batch upload")
						.build();
			}
			sourceAccountNumber = multiSourceAccount ? null : batchSourceAccountId;
			batchCurrency = currency.get();
		}

		// Multi-source forces INDIVIDUAL debit mode
		if (multiSourceAccount) {
			debitMode = DebitMode.INDIVIDUAL;
		}

		// Interbank batches (RTGS, ZIPIT) are bank-account sources only.
		//
		// Debit mode needs no gate of its own — for a BANK source, BULK is handled per transfer type at
		// dispatch: a ZIPIT bulk child is sent preApproved (credit-only) so zimswitch skips its debit leg,
		// and an RTGS bulk child skips the bank debit entirely and is credited by its own Trustlink
		// notification. Either way the basket is debited exactly once.
		//
		// That reasoning holds ONLY for a bank source. A wallet source is debited by walletClient, which has
		// no bulk path and no way to mark a child already-funded: the basket debit AND every child would each
		// hit the wallet, charging the customer twice. So a wallet source is refused for these batch types in
		// BOTH debit modes rather than quietly forced to INDIVIDUAL. Single (non-batch) RTGS from a wallet is
		// unaffected — it still routes through the wallet-to-RTGS suspense.
		// Per-rail kill switch, the same matrix the single transfers use. BATCH_PAYMENTS above gates batch
		// UPLOADS as a whole; this additionally kills one rail (e.g. RTGS) without disabling every batch.
		var railFeature = batchRailFeature(batchType);
		if (railFeature != null && !clientFeatureService.isEnabled(railFeature, WebUtil.getParticipantId())) {
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription(railFeature.getLabel() + " are not available at the moment")
					.build();
		}

		if (BatchType.RTGS_TRANSFER == batchType && "WALLET".equalsIgnoreCase(accountType)) {
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("RTGS batches are available from bank accounts only")
					.build();
		}

		if (BatchType.ZIPIT_TRANSFER == batchType && "WALLET".equalsIgnoreCase(accountType)) {
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("ZIPIT batches are available from bank accounts only")
					.build();
		}

		var effectiveSourceAccountBranch = multiSourceAccount ? null : sourceAccountBranch;
		systemSettingService.validateAccountBranch(effectiveSourceAccountBranch);

		var batch = Batch.builder()
				.type(batchType)
				.debitMode(debitMode)
				.multiSourceAccount(multiSourceAccount)
				.fileName(batchFile.getOriginalFilename())
				.entryValidationMode(batchEntryValidationMode)
				.reference(batchReference)
				.status(TranStatus.SUBMITTED)
				.initiatedBy(WebUtil.getUserId())
				.initiatorName(WebUtil.getUserFullName())
				.clientId(WebUtil.getParticipantId())
				// Department of the back office uploader; propagated to every child transaction in
				// postBatchTransactions so a department sees its own batch entries in the txn list.
				.groupId(WebUtil.getGroupId())
				.currency(batchCurrency)
				.sourceAccount(sourceAccountNumber)
				.sourceAccountName(sourceAccountName)
				.sourceAccountBranch(effectiveSourceAccountBranch)
				.beneficiaryDetailsOnStatement("true".equalsIgnoreCase(addBeneficiaryDetailsOnStatement))
				.build();

		if (!"None".equalsIgnoreCase(batchImttWaiverReason)) {
			batch.setImttWaived(true);
			batch.setImttWaiverReason(batchImttWaiverReason);
		}

		try {

			if (multiSourceAccount) {
				if (BatchType.INTERNAL_TRANSFER == batchType) {
					// Header-name binding (not positional): the optional per-row GL branch columns can be
					// present, absent or reordered without shifting the account/amount columns. A legacy
					// 4-column file still parses, leaving the branch fields null for BR to auto-derive.
					var entries = Util.readCsvByHeader(TransferCsvLiveMultiSource.class, batchFile.getInputStream());
					batch.setInternalTransferEntries(new ArrayList<>(entries));
				} else {
					var entries = Util.readCsv(RtgsCsvLineMultiSource.class, batchFile.getInputStream(), true);
					batch.setRtgsTransferEntries(new ArrayList<>(entries));
				}
			} else {
				if (BatchType.INTERNAL_TRANSFER == batchType) {
					var internalEntries = Util.readCsv(TransferCsvLive.class, batchFile.getInputStream(), true);
					batch.setInternalTransferEntries(internalEntries);
				} else {
					var rtgsEntries = Util.readCsv(RtgsCsvLine.class, batchFile.getInputStream(), true);
					batch.setRtgsTransferEntries(rtgsEntries);
				}
			}

		} catch (IOException e) {
			// A bad cell in the client's file (e.g. shifted columns putting a name where the amount
			// belongs) is a user error, not a system fault — name the row so they can fix it, and
			// keep the stack trace for the failures that ARE ours.
			var rowError = CsvUploadErrors.describe(e);
			if (rowError.isPresent()) {
				log.warn("Rejected batch upload: {}", rowError.get());
				return ActionResponseDto.builder()
						.responseCode(ResponseCodes.INVALID_REQUEST)
						.responseDescription(rowError.get())
						.build();
			}
			log.error("Error processing batch upload", e);
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("The uploaded file format is not recognized. Please download the correct template from 'How it works' and try again.")
					.build();
		}

		if (CollectionUtils.isEmpty(batch.getInternalTransferEntries()) &&
				CollectionUtils.isEmpty(batch.getRtgsTransferEntries())) {
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("No batch transaction in uploaded file!")
					.build();
		}

		// Validate that at least one entry has all required fields before creating the batch.
		// Without this, the async postBatchTransactions filters out all invalid rows,
		// leaving an empty batch that appears successful to the user.
		boolean hasValidEntries;
		if (BatchType.INTERNAL_TRANSFER == batchType) {
			hasValidEntries = batch.getInternalTransferEntries().stream().anyMatch(TransferCsvLive::isValidRequest);
		} else {
			hasValidEntries = batch.getRtgsTransferEntries().stream().anyMatch(RtgsCsvLine::isValidRequest);
		}

		if (!hasValidEntries) {
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("The uploaded file format is not recognized. Please download the correct template from 'How it works' and try again.")
					.build();
		}

		// Reject unknown per-row branch codes before the batch is persisted, so a mistyped branch fails
		// fast at upload with a row-identifying message instead of bouncing off BankersRealm later as a
		// failed entry.
		var branchValidation = validateMultiSourceInternalBranches(batch, multiSourceAccount, batchType);
		if (branchValidation.isPresent()) {
			return branchValidation.get();
		}

		// Refuse a spreadsheet-mangled account number here, where the uploader can fix the file. Left
		// alone it is approved, debited and only then bounced by the receiving bank.
		var accountValidation = validateEntryAccounts(batch, batchType);
		if (accountValidation.isPresent()) {
			return accountValidation.get();
		}

		batch = this.post(batch);

		//initiate action
		var queuedAction = QueuedAction.builder()
				.resourceId(batch.getId())
				.status(ActionStatus.PENDING)
				.createdBy(WebUtil.getUserId())
				.action(Action.BATCH_PAYMENT)
				.clientId(batch.getClientId())
				.build();

		// Sum batch entries — TIERED tier determination uses the basket total, not individual
		// entry amounts. Currency is single per batch (validated at upload time for TIERED).
		BigDecimal batchTotal = sumBatchEntryAmounts(batch);
		var actionResponse = authorizationService.initiateAction(queuedAction, batchTotal, batch.getCurrency());

		if (!"00".equalsIgnoreCase(actionResponse.getResponseCode())) {
			batch.setStatus(TranStatus.ERROR);
			put(batch);
			return actionResponse;
		}

		// Notify approvers that a batch awaits approval. initiateAction does not notify — every
		// resource notifies its own approvers (mirrors single transfers / beneficiaries). Unlike a
		// transfer there is no SIMPLE auto-process branch here: a batch always lands as a pending
		// action, so the notification is unconditional once initiation succeeds.
		notifyApprovers(batch, batchTotal, queuedAction.getId());

		//post transactions async
		transactionService.postBatchTransactions(batch, accountType, this);

		// Recorded here, not before the action is queued: an upload that fails validation or fails to
		// queue never becomes a batch anybody could approve, and is not worth a record.
		var event = AuditEvent.builder()
				.action(AuditAction.BATCH_UPLOADED)
				.result(AuditResult.SUCCESS)
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(batch.getId())
				.build();
		event.with("reference", batch.getReference());
		event.with("batchType", batchType);
		event.with("recordCount", batchEntryCount(batch));
		event.with("totalAmount", batchTotal);
		event.with("currency", batch.getCurrency());
		event.with("fileName", batchFile.getOriginalFilename());
		auditEventPublisher.publish(event);

		return ActionResponseDto.builder()
				.responseCode(ResponseCodes.SUCCESS)
				.responseDescription("Batch has been successfully submitted")
				.resourceId(batch.getId())
				.build();
	}

	/** How many rows the uploaded file actually carried — a batch holds one entry list or the other. */
	private int batchEntryCount(Batch batch) {

		if (!CollectionUtils.isEmpty(batch.getInternalTransferEntries())) {
			return batch.getInternalTransferEntries().size();
		}
		return CollectionUtils.isEmpty(batch.getRtgsTransferEntries()) ? 0 : batch.getRtgsTransferEntries().size();
	}

	/**
	 * Validates the optional per-row source/destination branch codes carried by a multi-source internal
	 * transfer batch. Only multi-source internal transfers expose these columns; every other batch type
	 * short-circuits to {@link Optional#empty()}. A blank branch is allowed (BankersRealm auto-derives
	 * the branch from the account number); a non-blank branch that is not a known code rejects the whole
	 * upload with a row-identifying message.
	 */
	/** The client feature a batch rail sits behind — its per-rail kill switch, matching single transfers. */
	private ClientFeature batchRailFeature(BatchType batchType) {

		return switch (batchType) {
			case RTGS_TRANSFER -> ClientFeature.RTGS;
			case ZIPIT_TRANSFER -> ClientFeature.ZIPIT;
			case INTERNAL_TRANSFER -> ClientFeature.INTERNAL_TRANSFER;
		};
	}

	private Optional<ActionResponseDto> validateMultiSourceInternalBranches(Batch batch, boolean multiSourceAccount,
	                                                                         BatchType batchType) {

		if (!multiSourceAccount || BatchType.INTERNAL_TRANSFER != batchType
				|| CollectionUtils.isEmpty(batch.getInternalTransferEntries())) {
			return Optional.empty();
		}

		var knownBranchCodes = systemSettingService.getAccountBranches().stream()
				.map(AccountBranchDto::getCode)
				.collect(Collectors.toSet());

		for (var entry : batch.getInternalTransferEntries()) {
			if (!(entry instanceof TransferCsvLiveMultiSource multiEntry) || !multiEntry.isValidRequest()) {
				continue;
			}

			var sourceBranch = multiEntry.getSourceAccountBranch();
			if (StringUtils.hasText(sourceBranch) && !knownBranchCodes.contains(sourceBranch)) {
				return Optional.of(unknownBranchResponse(sourceBranch, "source", multiEntry.getSourceAccount()));
			}

			var beneficiaryBranch = multiEntry.getBeneficiaryAccountBranch();
			if (StringUtils.hasText(beneficiaryBranch) && !knownBranchCodes.contains(beneficiaryBranch)) {
				return Optional.of(unknownBranchResponse(beneficiaryBranch, "beneficiary", multiEntry.getBeneficiaryAccount()));
			}
		}

		return Optional.empty();
	}

	private ActionResponseDto unknownBranchResponse(String branchCode, String side, String account) {

		return ActionResponseDto.builder()
				.responseCode(ResponseCodes.INVALID_REQUEST)
				.responseDescription(String.format(
						"Unknown %s branch code '%s' for account %s. Use a branch code from the template's reference list, "
								+ "or leave it blank to derive it from the account number.", side, branchCode, account))
				.build();
	}

	/**
	 * Repairs every account in the file (spacing, a text marker, a trailing ".00"), then refuses the upload on the first
	 * account that still cannot be one — the "9.14E+12" a spreadsheet leaves once it has thrown digits away, or a name in
	 * the account column. Covers the beneficiary account on every batch type and the source account on multi-source
	 * rows. Rows that fail isValidRequest are skipped here because the posting step skips them too.
	 */
	private Optional<ActionResponseDto> validateEntryAccounts(Batch batch, BatchType batchType) {

		if (BatchType.INTERNAL_TRANSFER == batchType) {
			var entries = batch.getInternalTransferEntries();
			for (int i = 0; i < entries.size(); i++) {
				var entry = entries.get(i);
				entry.setSourceAccount(AccountNumbers.normalize(entry.getSourceAccount()));
				entry.setBeneficiaryAccount(AccountNumbers.normalize(entry.getBeneficiaryAccount()));
				if (!entry.isValidRequest()) {
					continue;
				}
				var defect = rowAccountDefect(i, entry.getSourceAccount(), entry.getBeneficiaryAccount());
				if (defect.isPresent()) {
					return defect;
				}
			}
			return Optional.empty();
		}

		var entries = batch.getRtgsTransferEntries();
		for (int i = 0; i < entries.size(); i++) {
			var entry = entries.get(i);
			entry.setSourceAccount(AccountNumbers.normalize(entry.getSourceAccount()));
			entry.setBeneficiaryAccount(AccountNumbers.normalize(entry.getBeneficiaryAccount()));
			if (!entry.isValidRequest()) {
				continue;
			}
			var defect = rowAccountDefect(i, entry.getSourceAccount(), entry.getBeneficiaryAccount());
			if (defect.isPresent()) {
				return defect;
			}
		}
		return Optional.empty();
	}

	private Optional<ActionResponseDto> rowAccountDefect(int index, String sourceAccount, String beneficiaryAccount) {

		var reason = AccountNumbers.defect(sourceAccount, AccountNumbers.Source.FILE).map(defect -> "Source account " + defect)
				.or(() -> AccountNumbers.defect(beneficiaryAccount, AccountNumbers.Source.FILE).map(defect -> "Beneficiary account " + defect));

		// The header is line 1, so index + 2 is the row number the uploader sees in their spreadsheet —
		// the same numbering CsvUploadErrors uses for a parse failure.
		return reason.map(text -> ActionResponseDto.builder()
				.responseCode(ResponseCodes.INVALID_REQUEST)
				.responseDescription(String.format("Row %d: %s", index + 2, text))
				.build());
	}

	@Override
	public List<Batch> getClientBatches(String clientId) {

		return repository.findAllByClientIdOrderByUpdatedDesc(clientId);
	}

	@Override
	public Page<Batch> getClientBatches(String clientId, Pageable pageable) {

		return repository.findAllByClientId(clientId, pageable);
	}

	@Override
	public Page<Batch> searchClientBatchesByReference(String clientId, String reference, Pageable pageable) {

		return repository.findAllByClientIdAndReferenceContainingIgnoreCase(clientId, reference, pageable);
	}

	@Override
	public Page<Batch> getClientBatches(String clientId, String groupId, Pageable pageable) {

		if (groupId == null) {
			return getClientBatches(clientId, pageable);
		}
		return repository.findAllByClientIdAndGroupId(clientId, groupId, pageable);
	}

	@Override
	public Page<Batch> searchClientBatchesByReference(String clientId, String groupId, String reference, Pageable pageable) {

		if (groupId == null) {
			return searchClientBatchesByReference(clientId, reference, pageable);
		}
		return repository.findAllByClientIdAndGroupIdAndReferenceContainingIgnoreCase(clientId, groupId, reference, pageable);
	}

	@Override
	public List<Batch> geBatchesByStatuses(List<TranStatus> statuses) {

		return repository.findAllByStatusIn(statuses);
	}

	@Override
	public int claimForBulkDebit(String batchId, TranStatus from, TranStatus to) {

		return repository.claimForBulkDebit(batchId, from, to);
	}

	@Override
	public Optional<Batch> getClientBatch(String clientId, String batchId) {

		return repository.findFirstByIdAndClientId(batchId, clientId);
	}

	@SneakyThrows
	public Batch getAndValidateClientBatch(String clientId, String batchId) {

		var batchOptional = repository.findFirstByIdAndClientId(batchId, clientId);

		if (batchOptional.isEmpty()) {
			log.warn("Failed to locate batch with id: {} for clientId: {}, requestedBy: {}",
					batchId, clientId, WebUtil.getUserFullName());
			throw new ResourceNotFoundException("Failed to locate linked batch");
		}

		return batchOptional.get();
	}

	@Override
	public List<Transaction> getClientBatchTransactions(String clientId, String batchId) {

		return transactionService.getClientBatchTransactions(clientId, batchId);
	}

	// Sum the parsed CSV entries for the basket total. TIERED tier determination uses
	// this sum, not the individual entry amounts — a basket of 100 × $1,000 routes to the
	// $100,000 tier, not the $1,000 tier.
	private static BigDecimal sumBatchEntryAmounts(Batch batch) {
		BigDecimal total = BigDecimal.ZERO;
		if (!CollectionUtils.isEmpty(batch.getInternalTransferEntries())) {
			for (var entry : batch.getInternalTransferEntries()) {
				if (entry.getAmount() != null) total = total.add(entry.getAmount());
			}
		}
		if (!CollectionUtils.isEmpty(batch.getRtgsTransferEntries())) {
			for (var entry : batch.getRtgsTransferEntries()) {
				if (entry.getAmount() != null) total = total.add(entry.getAmount());
			}
		}
		return total;
	}

	private static int countBatchEntries(Batch batch) {
		int internal = CollectionUtils.isEmpty(batch.getInternalTransferEntries()) ? 0
				: batch.getInternalTransferEntries().size();
		int rtgs = CollectionUtils.isEmpty(batch.getRtgsTransferEntries()) ? 0
				: batch.getRtgsTransferEntries().size();
		return internal + rtgs;
	}

	/**
	 * Email the approvers who can act on this batch that it is awaiting approval. Mirrors the
	 * single-transfer notification: back office recipients are scoped to the initiator's department
	 * (plus department-less cross-department staff) when segregation is on, so who-gets-notified
	 * matches who-can-approve (see AuthorizationServiceImpl.validateDepartmentSegregation). Client
	 * batches notify the client's transaction approvers — clients carry no department.
	 */
	private void notifyApprovers(Batch batch, BigDecimal batchTotal, String actionId) {

		boolean isBackOfficeInitiated = !WebUtil.hasPermission(String.valueOf(ROLE_CLIENT));
		List<User> approvers;
		if (isBackOfficeInitiated) {
			String initiatorGroupId = batch.getGroupId();
			if (systemSettingService.isDepartmentSegregationEnabled() && initiatorGroupId != null) {
				approvers = userService.getClientUsersByPermissionAndGroup(
						WebUtil.getParticipantId(), SystemPermission.BATCH_APPROVE, initiatorGroupId);
			} else {
				approvers = userService.getClientUsersByPermission(
						WebUtil.getParticipantId(), SystemPermission.BATCH_APPROVE);
			}
		} else {
			approvers = userService.getClientUsersByPermission(
					batch.getClientId(), SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);
		}

		if (!CollectionUtils.isEmpty(approvers)) {
			var approverEmails = approvers.stream().map(User::getEmail).toArray(String[]::new);
			var notificationContent = getBatchApprovalRequiredEmailNotification(batch, batchTotal,
					countBatchEntries(batch), WebUtil.getParticipantName());
			var subject = String.format("Batch Payment Approval Needed | %s [%s]",
					WebUtil.getParticipantName(),
					org.apache.commons.lang3.StringUtils.substring(actionId, 0, 4));
			notificationService.sendEmail(approverEmails, subject, notificationContent, true);
		}
	}
}
