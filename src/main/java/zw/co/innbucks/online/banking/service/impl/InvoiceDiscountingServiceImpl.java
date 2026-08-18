package zw.co.innbucks.online.banking.service.impl;

import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.cp.lock.FencedLock;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.core.exception.ResourceNotFoundException;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.DebtorOptionDto;
import zw.co.innbucks.online.banking.domain.dto.FacilityHeadroomDto;
import zw.co.innbucks.online.banking.domain.dto.InvoiceBoReviewRequest;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.enums.InvoiceStatus;
import zw.co.innbucks.online.banking.domain.enums.OwnerType;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.Invoice;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.repository.InvoiceRepository;
import zw.co.innbucks.core.util.TransactionUtil;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AttachmentService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.OverdraftFacilityService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.util.ServiceUtils;
import zw.co.innbucks.online.banking.util.WebUtil;

import static zw.co.innbucks.core.util.Util.maskAccountNumber;
import static zw.co.innbucks.online.banking.util.ServiceUtils.escapeEmailHtml;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class InvoiceDiscountingServiceImpl extends AbstractJpaCrudService<Invoice>
		implements InvoiceDiscountingService {

	private static final List<InvoiceStatus> TERMINAL_STATUSES = List.of(
			InvoiceStatus.REJECTED, InvoiceStatus.CANCELLED, InvoiceStatus.COMPLETED, InvoiceStatus.ERROR);

	// upper bound on supporting documents per invoice — mirrors AttachmentPolicies.INVOICE_POLICY.maxCount
	public static final int MAX_SUPPORTING_DOCUMENTS = 5;

	// BR disbursement-chain stage markers persisted on invoice.externalStatus — the resume
	// state that lets a retried disbursement skip BR stages that already completed.
	public static final String BR_STAGE_APPLIED    = "APPLIED";
	public static final String BR_STAGE_SANCTIONED = "SANCTIONED";

	/** Every audit record about an invoice names it the same way. */
	private static final String AUDIT_RESOURCE_TYPE = "Invoice";

	protected final InvoiceRepository    repository;
	protected final ServiceConfig        serviceConfig;
	protected final SystemSettingService systemSettingService;
	protected final UserService          userService;
	protected final ActionService        actionService;
	protected final ClientAccountService accountService;
	protected final ParticipantService   participantService;
	protected final NotificationService  notificationService;
	protected final AuthorizationService authorizationService;
	protected final AttachmentService    attachmentService;
	protected final OverdraftFacilityService overdraftFacilityService;
	protected final ApprovalDelegator     approvalDelegator;
	protected final AuditEventPublisher   auditEventPublisher;
	protected final ClientFeatureService  clientFeatureService;
	protected final HazelcastInstance     hazelcastInstance;

	@Override
	public JpaCrudRepository<Invoice> getRepository() {
		return repository;
	}

	@Override
	public ActionResponseDto initiate(Invoice invoice) {

		// Whitelist-copy onto a FRESH entity: the inbound DTO binds privileged fields too (id,
		// status, clientId, approvedAmount, disbursement results, ...) and a forged value on any
		// of them must never survive to persistence — a client-supplied BANK_APPROVED would reach
		// the disbursement job with every approval skipped. The server owns everything else.
		var submitted = invoice;
		invoice = new Invoice();
		invoice.setInvoiceNumber(submitted.getInvoiceNumber());
		invoice.setAmount(submitted.getAmount());
		invoice.setCurrency(submitted.getCurrency());
		invoice.setIssueDate(submitted.getIssueDate());
		invoice.setDueDate(submitted.getDueDate());
		invoice.setSettlementAccount(submitted.getSettlementAccount());
		invoice.setDebtorParticipantId(submitted.getDebtorParticipantId());
		invoice.setNarration(StringUtils.hasText(submitted.getNarration())
				? submitted.getNarration().trim() : null);
		invoice.setAttachmentSessionId(submitted.getAttachmentSessionId());
		invoice.setAttachmentSessionIds(submitted.getAttachmentSessionIds());
		invoice.setRecourseTermsAccepted(submitted.isRecourseTermsAccepted());

		// server-owned identity — stamped here, not in the mapper, so no request shape can skip it
		invoice.setStatus(InvoiceStatus.INITIATED);
		invoice.setInitiatedBy(WebUtil.getUserId());
		invoice.setInitiatorName(WebUtil.getUserFullName());
		invoice.setClientId(WebUtil.getParticipantId());
		invoice.setReference(TransactionUtil.getStan());

		// collect the supporting-document upload sessions; tolerate the legacy single-id field
		var sessionIds = invoice.getAttachmentSessionIds();
		if ((sessionIds == null || sessionIds.isEmpty()) && StringUtils.hasText(invoice.getAttachmentSessionId())) {
			sessionIds = java.util.List.of(invoice.getAttachmentSessionId());
		}
		if (sessionIds == null || sessionIds.isEmpty()) {
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription("At least one supporting document is required")
					.build();
		}
		if (sessionIds.size() > MAX_SUPPORTING_DOCUMENTS) {
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription("You can attach at most " + MAX_SUPPORTING_DOCUMENTS + " supporting documents")
					.build();
		}
		invoice.setAttachmentSessionIds(sessionIds);

		// recourse terms — the initiator must accept that the bank may pursue the supplier
		// if the debtor has not paid by the due date. Enforced again for every approver in
		// processClientApproval; the binding text is snapshotted there at final approval.
		if (!invoice.isRecourseTermsAccepted()) {
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription("You must accept the recourse terms and conditions before submitting")
					.build();
		}

		// validate client
		var participantOptional = participantService.get(invoice.getClientId());

		if (participantOptional.isEmpty()) {
			log.warn("Failed to locate linked client with clientId: {}, requestedBy: {}",
					invoice.getClientId(), WebUtil.getUserFullName());
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription("Failed to locate linked client")
					.build();
		}

		var participant = participantOptional.get();

		// Type-level kill switch from the client feature matrix — the server-side half of the gate
		// (the view guard is not security). SCOPE, DELIBERATE: gates SUBMISSION only; withdrawing the
		// feature does not stop approvals or disbursement of invoices already in flight — unwinding
		// committed credit is a decision for the credit team, not a side effect of an admin toggle.
		if (!clientFeatureService.isEnabled(ClientFeature.INVOICE_DISCOUNTING, participant)) {
			log.warn("Invoice discounting feature is off for clientId: {}, requestedBy: {}",
					participant.getId(), WebUtil.getUserFullName());
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription("Invoice discounting is not available on this profile")
					.build();
		}

		// validate invoice discounting is enabled for this client
		if (!participant.isInvoiceDiscountingSupplierEnabled()) {
			log.warn("Invoice discounting not enabled for clientId: {}, requestedBy: {}",
					participant.getId(), WebUtil.getUserFullName());
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription("Invoice discounting is not enabled for your organisation")
					.build();
		}

		// validate debtor (linked Participant) exists and is enabled as a debtor
		var debtorParticipantOptional = participantService.get(invoice.getDebtorParticipantId());

		if (debtorParticipantOptional.isEmpty()) {
			log.warn("Failed to locate debtor participant with id: {}, requestedBy: {}",
					invoice.getDebtorParticipantId(), WebUtil.getUserFullName());
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription("Failed to locate selected debtor")
					.build();
		}

		var debtorParticipant = debtorParticipantOptional.get();

		if (!debtorParticipant.isInvoiceDiscountingDebtorEnabled()) {
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription("Selected debtor is not active")
					.build();
		}

		// prevent self-debtor (client invoicing themselves)
		if (invoice.getClientId().equals(debtorParticipant.getId())) {
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription("You cannot submit an invoice where your organisation is the debtor")
					.build();
		}

		// validate settlement account
		var settlementOptional = accountService.getClientAccount(
				WebUtil.getParticipantId(), invoice.getSettlementAccount());

		if (settlementOptional.isEmpty()) {
			log.warn("Failed to locate settlement account: {} for clientId: {}, requestedBy: {}",
					invoice.getSettlementAccount(), WebUtil.getParticipantId(), WebUtil.getUserFullName());
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription("Failed to locate linked settlement account")
					.build();
		}

		var settlementAccount = settlementOptional.get();

		// validate settlement account currency matches invoice currency
		if (settlementAccount.getCurrency() != invoice.getCurrency()) {
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription("Settlement account currency does not match invoice currency")
					.build();
		}

		// validate amount
		if (invoice.getAmount() == null || invoice.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription("Amount must be greater than zero")
					.build();
		}

		// per-invoice cap (system setting, nullable = no cap)
		var maxInvoiceAmount = systemSettingService.getInvoiceDiscountingMaxInvoiceAmount();
		if (maxInvoiceAmount != null && invoice.getAmount().compareTo(maxInvoiceAmount) > 0) {
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription(String.format("Invoice amount exceeds the maximum allowed of %s",
							maxInvoiceAmount.toPlainString()))
					.build();
		}

		// validate dates
		if (invoice.getIssueDate() == null || invoice.getDueDate() == null) {
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription("Issue date and due date are required")
					.build();
		}

		if (invoice.getIssueDate().isAfter(LocalDate.now())) {
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription("Issue date cannot be in the future")
					.build();
		}

		// max invoice age / seasoning (system setting, nullable = no limit)
		var maxInvoiceAgeDays = systemSettingService.getInvoiceDiscountingMaxInvoiceAgeDays();
		if (maxInvoiceAgeDays != null) {
			var oldestAllowedIssueDate = LocalDate.now().minusDays(maxInvoiceAgeDays);
			if (invoice.getIssueDate().isBefore(oldestAllowedIssueDate)) {
				return ActionResponseDto.builder()
						.responseCode("06")
						.responseDescription(String.format(
								"Invoice issue date is older than the maximum allowed age of %d days",
								maxInvoiceAgeDays))
						.build();
			}
		}

		if (!invoice.getDueDate().isAfter(invoice.getIssueDate())) {
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription("Due date must be after issue date")
					.build();
		}

		var minTenorDays = systemSettingService.getInvoiceDiscountingMinTenorDays();
		var minDueDate = LocalDate.now().plusDays(minTenorDays);
		if (invoice.getDueDate().isBefore(minDueDate)) {
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription(String.format("Due date must be at least %d days from today", minTenorDays))
					.build();
		}

		// duplicate check — only blocks if a non-terminal invoice already exists for the same
		// (invoiceNumber, debtor, client) tuple. REJECTED / CANCELLED / COMPLETED / ERROR records can
		// be reused so a corrected resubmit isn't blocked by a stale record.
		if (repository.existsActiveByInvoiceNumberAndDebtorParticipantIdAndClientId(
				invoice.getInvoiceNumber(), invoice.getDebtorParticipantId(), invoice.getClientId(),
				TERMINAL_STATUSES)) {
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription("An invoice with this number is already in flight against this debtor")
					.build();
		}

		// facility expiry — the overdraft that bridges the supplier is registered with an expiry date;
		// the bank cannot fund an invoice that matures after the facility itself expires.
		if (participant.getDiscountingSupplierLimitExpiry() != null
				&& invoice.getDueDate().isAfter(participant.getDiscountingSupplierLimitExpiry())) {
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription(String.format(
							"Invoice due date is after your facility limit expiry (%s). The bank cannot fund an invoice that matures after the facility expires",
							participant.getDiscountingSupplierLimitExpiry()))
					.build();
		}

		// supplier-side limit (caps total exposure per supplier)
		if (participant.getDiscountingSupplierLimit() != null) {
			var outstanding = repository.sumOutstandingAmountByClientId(
					invoice.getClientId(), TERMINAL_STATUSES);
			var projectedTotal = outstanding.add(invoice.getAmount());
			if (projectedTotal.compareTo(participant.getDiscountingSupplierLimit()) > 0) {
				return ActionResponseDto.builder()
						.responseCode("06")
						.responseDescription("Supplier limit exceeded. Outstanding invoices plus this amount exceed your approved limit")
						.build();
			}
		}

		// debtor-side limit (caps what the bank will be owed by this debtor across all suppliers)
		if (debtorParticipant.getDiscountingDebtorLimit() != null) {
			var debtorOutstanding = repository.sumOutstandingAmountByDebtorParticipantId(
					invoice.getDebtorParticipantId(), TERMINAL_STATUSES);
			var projectedDebtorTotal = debtorOutstanding.add(invoice.getAmount());
			if (projectedDebtorTotal.compareTo(debtorParticipant.getDiscountingDebtorLimit()) > 0) {
				return ActionResponseDto.builder()
						.responseCode("06")
						.responseDescription(
								"Debtor exposure limit exceeded. Outstanding invoices against this debtor plus this amount exceed the bank's approved limit for the debtor")
						.build();
			}
		}

		// denormalize supplier name (prevents client-side spoofing); other supplier details fetch from Participant on demand
		invoice.setSupplierName(participant.getName());

		// denormalize debtor name onto invoice; other debtor details fetch from the linked Participant on demand
		invoice.setDebtorName(debtorParticipant.getName());

		// set settlement account number
		invoice.setSettlementAccount(settlementAccount.getAccountNumber());

		// save invoice
		invoice = this.post(invoice);

		// bind every staged upload to this invoice — atomic with the invoice creation because
		// we're inside the @Transactional boundary, so a bad session rolls the whole submission back
		for (var sessionId : invoice.getAttachmentSessionIds()) {
			attachmentService.completeSession(sessionId, OwnerType.INVOICE, invoice.getId());
		}

		// create queued action for client approval workflow
		var queuedAction = QueuedAction.builder()
				.resourceId(invoice.getId())
				.status(ActionStatus.PENDING)
				.createdBy(WebUtil.getUserId())
				.action(Action.INVOICE_DISCOUNTING)
				.clientId(invoice.getClientId())
				.build();

		// Amount-aware overload. At a TIERED participant the required approval tier is derived from the
		// action's amount; the no-amount overload can only be used by the amount-less actions whitelisted
		// in AuthorizationServiceImpl.isAmountLessAction. Call it here and no tier can be resolved, so
		// EVERY invoice at a TIERED client is refused on submit and left in ERROR.
		var actionResponse = authorizationService.initiateAction(
				queuedAction, invoice.getAmount(), invoice.getCurrency());

		if (!"00".equalsIgnoreCase(actionResponse.getResponseCode())) {
			invoice.setStatus(InvoiceStatus.ERROR);
			invoice.setResponseCode(actionResponse.getResponseCode());
			invoice.setResponseDescription(actionResponse.getResponseDescription());
			put(invoice);

			// The submission is over and the invoice is parked in ERROR — a queue that refused the action
			// is precisely the failure the trail should hold, so it is recorded before we return.
			auditEventPublisher.publishFailure(AuditAction.INVOICE_DISCOUNTING_INITIATED,
					actionResponse.getResponseDescription(), invoiceDetails(invoice));

			return actionResponse;
		}

		// notify approvers
		var approvers = userService.getClientUsersByPermission(participant.getId(),
				SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);

		if (!approvers.isEmpty()) {
			var approverEmails = approvers.stream().map(User::getEmail).toArray(String[]::new);
			var subject = String.format("Invoice Discounting Approval Needed | %s [%s]",
					WebUtil.getParticipantName(), invoice.getReference());
			var content = getApprovalRequiredEmailBody(invoice, participant.getName());
			notificationService.sendEmail(approverEmails, subject, content, true);
		}

		// set response details
		invoice.setResponseCode("003");
		invoice.setResponseDescription("Invoice submitted and is now pending authorization");
		put(invoice);

		auditEventPublisher.publishSuccess(AuditAction.INVOICE_DISCOUNTING_INITIATED, AUDIT_RESOURCE_TYPE,
				invoice.getId(), invoiceDetails(invoice));

		// SIMPLE auth: chain into initiateActionApproval so the wizard's authorize step has a token reference
		// (and OTP fired if 2FA is on). Mirrors TransactionServiceImpl.initiate.
		if (AuthType.SIMPLE == participant.getAuthType()) {
			return authorizationService.initiateActionApproval(queuedAction);
		}

		// BASIC/EXTENDED: initiator can't self-approve. Return responseCode "003" so the wizard JS
		// treats this as the "submitted, awaiting approval" success path (matching transfers).
		return ActionResponseDto.builder()
				.resourceId(invoice.getId())
				.responseCode(invoice.getResponseCode())
				.twoFactorAuthEnabled(actionResponse.isTwoFactorAuthEnabled())
				.responseDescription("Your invoice has been successfully submitted and is now pending "
						+ "authorization from another user.")
				.build();
	}

	@Override
	@SneakyThrows
	public ActionResponseDto initiateApproval(String invoiceId) {

		var invoiceOptional = repository.findFirstByIdAndClientId(invoiceId, WebUtil.getParticipantId());

		if (invoiceOptional.isEmpty()) {
			log.warn("Failed to locate invoice with id: {} for clientId: {}, requestedBy: {}",
					invoiceId, WebUtil.getParticipantId(), WebUtil.getUserFullName());
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription("Failed to locate linked invoice")
					.build();
		}

		var invoice = invoiceOptional.get();

		// validate status is eligible for approval
		if (InvoiceStatus.INITIATED != invoice.getStatus()
				&& InvoiceStatus.PARTIALLY_APPROVED != invoice.getStatus()) {
			throw new ValidationException("The invoice is no longer eligible for approval");
		}

		var queuedActionOptional = actionService.getActionByResource(
				invoice.getId(), WebUtil.getParticipantId());

		if (queuedActionOptional.isEmpty()) {
			log.warn("Failed to locate linked action for invoiceId: {} linked to clientId: {}, requestedBy: {}",
					invoice.getId(), WebUtil.getParticipantId(), WebUtil.getUserFullName());
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription("Failed to locate linked approval action")
					.build();
		}

		return authorizationService.initiateActionApproval(queuedActionOptional.get());
	}

	@Override
	public Invoice processClientApproval(ActionApprovalRequest request) {

		// recourse terms — every approver re-accepts as part of their authorization.
		// Rejection doesn't carry acceptance, so only the APPROVED path is gated.
		if (ApprovalStatus.APPROVED == request.getStatus()
				&& !Boolean.TRUE.equals(request.getRecourseTermsAccepted())) {
			return Invoice.builder()
					.responseCode("06")
					.responseDescription("You must accept the recourse terms and conditions before approving")
					.build();
		}

		return approvalDelegator.process(request, new ApprovalFlowHooks());
	}

	/**
	 * Variance points for {@link ApprovalDelegator} — the flow order lives there, and with it the ONE
	 * place an approval is audited. Hand-rolling this flow (as invoice discounting did) means every
	 * approve/verify/reject of an invoice goes unrecorded, on the one resource in the app that ends in
	 * the bank lending money against it.
	 */
	private final class ApprovalFlowHooks implements ApprovalDelegator.Hooks<Invoice, Invoice> {

		@Override
		public Optional<QueuedAction> resolveAction(ActionApprovalRequest request) {
			if (ApprovalStatus.APPROVED == request.getStatus()) {
				return actionService.get(request.getActionId());
			}
			return actionService.getActionByResource(request.getResourceId(), WebUtil.getParticipantId());
		}

		@Override
		public Optional<Invoice> loadResource(QueuedAction action, ActionApprovalRequest request) {
			// Client-scoped, so an invoice belonging to another participant is simply never found. This
			// IS the ownership check the hand-rolled flow ran after loading, moved into the load itself.
			return repository.findFirstByIdAndClientId(action.getResourceId(), WebUtil.getParticipantId());
		}

		@Override
		public boolean isEligible(Invoice invoice) {
			return InvoiceStatus.INITIATED == invoice.getStatus()
					|| InvoiceStatus.PARTIALLY_APPROVED == invoice.getStatus();
		}

		@Override
		public Invoice actionNotFound(ActionApprovalRequest request) {
			log.warn("Failed to locate linked action for resourceId: {} linked to clientId: {}, requestedBy: {}",
					request.getResourceId(), WebUtil.getParticipantId(), WebUtil.getUserFullName());
			return Invoice.builder()
					.responseCode("04")
					.responseDescription("Failed to locate linked invoice")
					.build();
		}

		@Override
		public Invoice resourceNotFound(QueuedAction action) {
			log.warn("Failed to locate invoice with id: {} for clientId: {}, requestedBy: {}",
					action.getResourceId(), WebUtil.getParticipantId(), WebUtil.getUserFullName());
			return Invoice.builder()
					.responseCode("06")
					.responseDescription("Failed to locate linked invoice")
					.build();
		}

		@Override
		public Invoice notEligible(Invoice invoice) {
			log.warn("Attempted approval on invoice {} in non-approvable status {}",
					invoice.getId(), invoice.getStatus());
			return Invoice.builder()
					.responseCode("06")
					.responseDescription("Invoice is no longer eligible for approval")
					.build();
		}

		@Override
		public Invoice approved(Invoice invoice, ActionApprovalRequest request,
		                        ActionResponseDto authResponse) {
			invoice.setApprovedBy(WebUtil.prependCurrentUser(invoice.getApprovedBy()));
			// snapshot the recourse wording the final approver accepted — this is the binding
			// version for future audit; later edits to the setting don't affect this invoice
			invoice.setRecourseTerms(systemSettingService.getInvoiceDiscountingRecourseTerms());
			invoice.setStatus(InvoiceStatus.APPROVED);
			invoice.setResponseCode("00");
			invoice.setResponseDescription("Approved and pending bank review");
			put(invoice);

			// send BO review notification email
			sendBoReviewNotification(invoice);

			return invoice;
		}

		@Override
		public Invoice partiallyApproved(Invoice invoice, ActionResponseDto authResponse) {
			invoice.setApprovedBy(WebUtil.prependCurrentUser(invoice.getApprovedBy()));
			invoice.setStatus(InvoiceStatus.PARTIALLY_APPROVED);
			invoice.setResponseCode("01");
			invoice.setResponseDescription("Invoice partially approved and pending final authorization");
			put(invoice);
			return invoice;
		}

		@Override
		public Invoice rejected(Invoice invoice, ActionApprovalRequest request,
		                        ActionResponseDto authResponse) {
			invoice.setRejectedBy(WebUtil.prependCurrentUser(invoice.getRejectedBy()));
			invoice.setStatus(InvoiceStatus.REJECTED);
			invoice.setRejectedReason(request.getMessage());
			invoice.setResponseCode(authResponse.getResponseCode());
			invoice.setResponseDescription(authResponse.getResponseDescription());
			put(invoice);

			// notify initiator of rejection
			notifyInitiatorOfRejection(invoice);

			return invoice;
		}

		@Override
		public Invoice unhandled(ActionResponseDto authResponse) {
			// A refused authorization (bad OTP, not an approver, already decided) used to fall out of the
			// if/else chain and return the invoice UNTOUCHED — carrying its "003 / pending authorization"
			// text, which the wizard then showed as the error. Return the real reason instead.
			return Invoice.builder()
					.responseCode(authResponse.getResponseCode())
					.responseDescription(authResponse.getResponseDescription())
					.build();
		}
	}

	@Override
	@SneakyThrows
	public Invoice cancel(String invoiceId) {

		var invoice = getAndValidateInvoice(WebUtil.getParticipantId(), invoiceId);

		// only the initiator may cancel — prevents another approver on the same client
		// from short-circuiting an in-flight approval
		if (!WebUtil.getUserId().equals(invoice.getInitiatedBy())) {
			log.warn("User {} attempted to cancel invoice {} initiated by {}",
					WebUtil.getUserId(), invoice.getId(), invoice.getInitiatedBy());
			throw new ValidationException("Only the initiator can cancel this invoice");
		}

		// validate status can be cancelled
		if (InvoiceStatus.INITIATED != invoice.getStatus()
				&& InvoiceStatus.PARTIALLY_APPROVED != invoice.getStatus()) {
			throw new ValidationException("The invoice is no longer eligible for cancellation");
		}

		invoice.setStatus(InvoiceStatus.CANCELLED);
		invoice.setResponseCode("02");
		invoice.setResponseDescription("Invoice cancelled by initiator");

		// invalidate queued action
		actionService.getActionByResource(invoiceId, WebUtil.getParticipantId())
				.ifPresent(action -> {
					action.setStatus(ActionStatus.CANCELLED);
					actionService.put(action);
				});

		var cancelled = put(invoice);

		auditEventPublisher.publishSuccess(AuditAction.INVOICE_DISCOUNTING_CANCELLED, AUDIT_RESOURCE_TYPE,
				cancelled.getId(), invoiceDetails(cancelled));

		return cancelled;
	}

	@Override
	public Page<Invoice> getClientInvoices(String clientId, String search, Pageable pageable) {
		if (StringUtils.hasText(search)) {
			return repository.searchByClientId(clientId, ServiceUtils.escapeLikeWildcards(search), pageable);
		}
		return repository.findAllByClientId(clientId, pageable);
	}

	@Override
	@SneakyThrows
	@Transactional(readOnly = true)
	public List<DebtorOptionDto> getDebtorOptions() {

		var participant = participantService.get(WebUtil.getParticipantId())
				.orElseThrow(() -> new ValidationException("Failed to locate linked client"));

		// Same two gates as initiate(): the view guard is not security, and this endpoint answers
		// "which corporates does the bank lend against, and by name" — nothing a client outside the
		// feature (or not enabled as a supplier) has any business enumerating.
		if (!clientFeatureService.isEnabled(ClientFeature.INVOICE_DISCOUNTING, participant)) {
			throw new ValidationException("Invoice discounting is not available on this profile");
		}
		if (!participant.isInvoiceDiscountingSupplierEnabled()) {
			throw new ValidationException("Invoice discounting is not enabled for your organisation");
		}

		// Slim projection ON PURPOSE — the dropdown needs id + name, and the full participant
		// carries the bank's per-debtor exposure limits, contact email and BR identifiers.
		return participantService.getEnabledDebtorsForClient(participant.getId()).stream()
				.map(debtor -> new DebtorOptionDto(debtor.getId(), debtor.getName()))
				.toList();
	}

	@Override
	public BigDecimal getSupplierOutstanding(String clientId) {
		return repository.sumOutstandingAmountByClientId(clientId, TERMINAL_STATUSES);
	}

	@Override
	public BigDecimal getDebtorOutstanding(String debtorParticipantId) {
		return repository.sumOutstandingAmountByDebtorParticipantId(debtorParticipantId, TERMINAL_STATUSES);
	}

	@Override
	public FacilityHeadroomDto getFacilityHeadroom(String clientId) {
		var supplier = participantService.get(clientId).orElse(null);
		var supplierLimit = supplier == null ? null : supplier.getDiscountingSupplierLimit();
		var limitExpiry = supplier == null ? null : supplier.getDiscountingSupplierLimitExpiry();
		var outstanding = repository.sumOutstandingAmountByClientId(clientId, TERMINAL_STATUSES);
		var available = supplierLimit == null ? null : supplierLimit.subtract(outstanding);
		return FacilityHeadroomDto.builder()
				.supplierLimit(supplierLimit)
				.limitExpiry(limitExpiry)
				.outstanding(outstanding)
				.available(available)
				.state(deriveHeadroomState(supplierLimit, available))
				.build();
	}

	private FacilityHeadroomDto.State deriveHeadroomState(BigDecimal supplierLimit, BigDecimal available) {
		if (supplierLimit == null || available == null) {
			return FacilityHeadroomDto.State.HEALTHY;
		}
		if (available.signum() < 0) {
			return FacilityHeadroomDto.State.EXCEEDED;
		}
		// Warning when available is 20% or less of the configured limit.
		var warningThreshold = supplierLimit.multiply(new BigDecimal("0.20"));
		if (available.compareTo(warningThreshold) <= 0) {
			return FacilityHeadroomDto.State.WARNING;
		}
		return FacilityHeadroomDto.State.HEALTHY;
	}

	// --- Back Office ---

	@Override
	public Page<Invoice> getAllInvoices(String search, Pageable pageable) {
		if (StringUtils.hasText(search)) {
			return repository.searchAll(ServiceUtils.escapeLikeWildcards(search), pageable);
		}
		return repository.findAllBy(pageable);
	}

	@Override
	public Page<Invoice> getInvoicesByStatus(InvoiceStatus status, String search, Pageable pageable) {
		if (StringUtils.hasText(search)) {
			return repository.searchByStatus(status, ServiceUtils.escapeLikeWildcards(search), pageable);
		}
		return repository.findAllByStatus(status, pageable);
	}

	@Override
	@SneakyThrows
	public Invoice boReview(String invoiceId, InvoiceBoReviewRequest request) {

		var invoice = get(invoiceId)
				.orElseThrow(() -> new ResourceNotFoundException("Invoice not found"));

		if (invoice.getStatus() != InvoiceStatus.APPROVED) {
			throw new ValidationException("Invoice is not eligible for review. Current status: " + invoice.getStatus());
		}

		if (request.getApprovedAmount().compareTo(invoice.getAmount()) > 0) {
			throw new ValidationException("Approved amount cannot exceed the original invoice amount");
		}

		// require adjustment reason when amount differs
		if (request.getApprovedAmount().compareTo(invoice.getAmount()) != 0
				&& !StringUtils.hasText(request.getAdjustmentReason())) {
			throw new ValidationException(
					"Adjustment reason is required when the approved amount differs from the original amount");
		}

		invoice.setApprovedAmount(request.getApprovedAmount());
		invoice.setAdjustmentReason(request.getAdjustmentReason());
		invoice.setBoReviewedBy(WebUtil.getUserId());
		invoice.setBoReviewedByName(WebUtil.getUserFullName());
		invoice.setStatus(InvoiceStatus.PENDING_BANK_APPROVAL);

		log.info("Invoice {} reviewed by {} — approvedAmount: {}",
				invoice.getReference(), WebUtil.getUserFullName(),
				request.getApprovedAmount());

		var reviewed = put(invoice);

		// The reviewer can approve LESS than the invoice was raised for, which changes what the client is
		// paid — so the trail carries the adjusted figure and the reason given for it, not just "reviewed".
		var details = invoiceDetails(reviewed);
		details.put("approvedAmount", reviewed.getApprovedAmount());
		details.put("adjustmentReason", reviewed.getAdjustmentReason());
		auditEventPublisher.publishSuccess(AuditAction.INVOICE_DISCOUNTING_BANK_REVIEWED, AUDIT_RESOURCE_TYPE,
				reviewed.getId(), details);

		return reviewed;
	}

	@Override
	@SneakyThrows
	public Invoice boApprove(String invoiceId) {

		var invoice = get(invoiceId)
				.orElseThrow(() -> new ResourceNotFoundException("Invoice not found"));

		if (invoice.getStatus() != InvoiceStatus.PENDING_BANK_APPROVAL) {
			throw new ValidationException(
					"Invoice is not eligible for approval. Current status: " + invoice.getStatus());
		}

		// enforce dual control: approver must differ from reviewer
		if (WebUtil.getUserId().equals(invoice.getBoReviewedBy())) {
			throw new ValidationException("The same user cannot both review and approve an invoice");
		}

		// re-validate facility limits at approval time (amount may have changed since initiation)
		var amountToCheck = invoice.getApprovedAmount() != null ? invoice.getApprovedAmount() : invoice.getAmount();
		var participantOptional = participantService.get(invoice.getClientId());

		if (participantOptional.isPresent()) {
			var participant = participantOptional.get();
			if (participant.getDiscountingSupplierLimit() != null) {
				var outstanding = repository.sumOutstandingAmountByClientId(
						invoice.getClientId(), TERMINAL_STATUSES);
				// exclude this invoice's own amount from outstanding (it's already counted)
				var outstandingExcludingSelf = outstanding.subtract(invoice.getAmount());
				var projectedTotal = outstandingExcludingSelf.add(amountToCheck);
				if (projectedTotal.compareTo(participant.getDiscountingSupplierLimit()) > 0) {
					throw new ValidationException(
							"Supplier limit exceeded. Outstanding invoices plus the approved amount exceed the client's approved limit");
				}
			}
		}

		// re-validate debtor exposure limit at approval time (amount may have changed since initiation)
		var debtorParticipantOptional = participantService.get(invoice.getDebtorParticipantId());
		if (debtorParticipantOptional.isPresent()
				&& debtorParticipantOptional.get().getDiscountingDebtorLimit() != null) {
			var debtorLimit = debtorParticipantOptional.get().getDiscountingDebtorLimit();
			var debtorOutstanding = repository.sumOutstandingAmountByDebtorParticipantId(
					invoice.getDebtorParticipantId(), TERMINAL_STATUSES);
			var debtorOutstandingExcludingSelf = debtorOutstanding.subtract(invoice.getAmount());
			var projectedDebtorTotal = debtorOutstandingExcludingSelf.add(amountToCheck);
			if (projectedDebtorTotal.compareTo(debtorLimit) > 0) {
				throw new ValidationException(
						"Debtor exposure limit exceeded. Outstanding invoices against this debtor plus the approved amount exceed the bank's approved limit for the debtor");
			}
		}

		invoice.setBoApprovedBy(WebUtil.getUserId());
		invoice.setBoApprovedByName(WebUtil.getUserFullName());
		invoice.setStatus(InvoiceStatus.BANK_APPROVED);

		log.info("Invoice {} BO-approved by {}", invoice.getReference(), WebUtil.getUserFullName());

		// notify client of BO approval
		notifyClientOfBoApproval(invoice);

		var approved = put(invoice);

		// Dual control is the point of this step, so the record names BOTH halves of it: whoever reviewed
		// the invoice, and whoever approved it. They are enforced to be different people.
		var details = invoiceDetails(approved);
		details.put("approvedAmount", approved.getApprovedAmount());
		details.put("reviewedBy", approved.getBoReviewedByName());
		auditEventPublisher.publishSuccess(AuditAction.INVOICE_DISCOUNTING_BANK_APPROVED, AUDIT_RESOURCE_TYPE,
				approved.getId(), details);

		return approved;
	}

	@Override
	@SneakyThrows
	public Invoice boReject(String invoiceId, String reason) {

		if (!StringUtils.hasText(reason)) {
			throw new ValidationException("Rejection reason is required");
		}

		var invoice = get(invoiceId)
				.orElseThrow(() -> new ResourceNotFoundException("Invoice not found"));

		// can reject from APPROVED, ON_HOLD, or PENDING_BANK_APPROVAL
		if (invoice.getStatus() != InvoiceStatus.APPROVED
				&& invoice.getStatus() != InvoiceStatus.ON_HOLD
				&& invoice.getStatus() != InvoiceStatus.PENDING_BANK_APPROVAL) {
			throw new ValidationException(
					"Invoice is not eligible for rejection. Current status: " + invoice.getStatus());
		}

		invoice.setBoRejectedBy(WebUtil.getUserId());
		invoice.setBoRejectedByName(WebUtil.getUserFullName());
		invoice.setBoRejectedReason(reason);
		invoice.setStatus(InvoiceStatus.REJECTED);

		log.info("Invoice {} BO-rejected by {} — reason: {}",
				invoice.getReference(), WebUtil.getUserFullName(), reason);

		// notify client of BO rejection
		notifyClientOfBoRejection(invoice);

		var rejected = put(invoice);

		var details = invoiceDetails(rejected);
		details.put("reason", reason);
		auditEventPublisher.publishSuccess(AuditAction.INVOICE_DISCOUNTING_BANK_REJECTED, AUDIT_RESOURCE_TYPE,
				rejected.getId(), details);

		return rejected;
	}

	@Override
	@SneakyThrows
	public Invoice boHold(String invoiceId, String reason) {

		if (!StringUtils.hasText(reason)) {
			throw new ValidationException("Hold reason is required");
		}

		var invoice = get(invoiceId)
				.orElseThrow(() -> new ResourceNotFoundException("Invoice not found"));

		// hold only from APPROVED — before BO review picks up the invoice
		if (invoice.getStatus() != InvoiceStatus.APPROVED) {
			throw new ValidationException(
					"Invoice is not eligible for hold. Current status: " + invoice.getStatus());
		}

		invoice.setHeldBy(WebUtil.getUserId());
		invoice.setHeldByName(WebUtil.getUserFullName());
		invoice.setHoldReason(reason);
		invoice.setStatus(InvoiceStatus.ON_HOLD);

		log.info("Invoice {} placed on hold by {} — reason: {}",
				invoice.getReference(), WebUtil.getUserFullName(), reason);

		notifyClientOfHold(invoice);

		var held = put(invoice);

		var details = invoiceDetails(held);
		details.put("reason", reason);
		auditEventPublisher.publishSuccess(AuditAction.INVOICE_DISCOUNTING_HELD, AUDIT_RESOURCE_TYPE,
				held.getId(), details);

		return held;
	}

	@Override
	@SneakyThrows
	public Invoice boReleaseHold(String invoiceId) {

		var invoice = get(invoiceId)
				.orElseThrow(() -> new ResourceNotFoundException("Invoice not found"));

		if (invoice.getStatus() != InvoiceStatus.ON_HOLD) {
			throw new ValidationException(
					"Invoice is not on hold. Current status: " + invoice.getStatus());
		}

		// return to APPROVED so BO review can pick it up again
		invoice.setStatus(InvoiceStatus.APPROVED);

		log.info("Invoice {} released from hold by {}",
				invoice.getReference(), WebUtil.getUserFullName());

		notifyClientOfHoldRelease(invoice);

		var released = put(invoice);

		auditEventPublisher.publishSuccess(AuditAction.INVOICE_DISCOUNTING_HOLD_RELEASED, AUDIT_RESOURCE_TYPE,
				released.getId(), invoiceDetails(released));

		return released;
	}

	// --- Private helpers ---

	/**
	 * The business context every invoice audit record carries. A record that says only "an invoice was
	 * approved" answers nothing — the questions asked of this trail are which invoice, for how much,
	 * against which debtor, and into whose account. Returned mutable so callers can add the few fields
	 * specific to their step (the bank's adjusted amount, a hold reason, a disbursement reference).
	 * <p>
	 * The settlement account is passed through as-is: AuditSanitizer masks it to its last four digits,
	 * the same treatment every other account number in the trail gets.
	 */
	private Map<String, Object> invoiceDetails(Invoice invoice) {

		Map<String, Object> details = new LinkedHashMap<>();
		details.put("reference", invoice.getReference());
		details.put("invoiceNumber", invoice.getInvoiceNumber());
		details.put("amount", invoice.getAmount());
		details.put("currency", invoice.getCurrency());
		details.put("status", invoice.getStatus());
		details.put("debtorName", invoice.getDebtorName());
		details.put("settlementAccount", invoice.getSettlementAccount());

		return details;
	}

	@SneakyThrows
	private Invoice getAndValidateInvoice(String clientId, String invoiceId) {

		var invoiceOptional = repository.findFirstByIdAndClientId(invoiceId, clientId);

		if (invoiceOptional.isEmpty()) {
			log.warn("Failed to locate invoice with id: {} for clientId: {}, requestedBy: {}",
					invoiceId, clientId, WebUtil.getUserFullName());
			throw new ResourceNotFoundException("Failed to locate linked invoice");
		}

		return invoiceOptional.get();
	}

	// --- Disbursement pipeline (job-driven, no authenticated user) ---

	// NOT_SUPPORTED is load-bearing: the loop wraps remote BR money calls, and under the class-level
	// @Transactional every claim and DISBURSED write would be one uncommitted flush until the WHOLE
	// run commits — invisible to another node, and a poisoned transaction late in the run would roll
	// back (and therefore re-disburse) invoices whose BR transfer already executed. Outside a
	// transaction each repository write commits on its own, the claim/call/record shape the
	// transaction and STP-action processors use for the same reason.
	@Override
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public void processPendingDisbursements() {

		// One runner cluster-wide: the claim below fences per-row double processing, but this job
		// moves money, so two nodes must never even race the queue (same pattern as the transaction
		// pollers). Covers BOTH entry points — the cron and the QA run-now endpoint — because the
		// lock lives here, not in the scheduler. A node that misses the lock skips; next tick retries.
		FencedLock lock = hazelcastInstance.getCPSubsystem().getLock("invoice-disbursement-poller");
		if (!lock.tryLock()) {
			log.debug("Invoice disbursement poller is running on another instance — skipping this cycle");
			return;
		}
		try {
			var pending = repository.findAllByStatusInOrderByCreatedAsc(
					List.of(InvoiceStatus.BANK_APPROVED, InvoiceStatus.SUBMITTED));

			for (var invoice : pending) {
				try {
					processDisbursement(invoice);
				} catch (Exception exception) {
					// one bad invoice must not halt the rest of the queue
					log.error("Disbursement processing failed for invoice: {}", invoice.getReference(), exception);
				}
			}
		} finally {
			lock.unlock();
		}
	}

	private void processDisbursement(Invoice invoice) {

		// A SUBMITTED row whose last claim cleared responseDescription and nothing wrote one back
		// means the previous attempt got NO answer — the node died between the claim and recording
		// an outcome. The BR chain runs inside ONE call (apply → sanction → settlement transfer),
		// so the transfer may have paid the supplier with the response lost; retrying risks paying
		// twice. Park it for the credit team to reconcile against BR instead.
		if (InvoiceStatus.SUBMITTED == invoice.getStatus()
				&& !StringUtils.hasText(invoice.getResponseDescription())) {
			parkOutcomeUnknown(invoice,
					"Previous disbursement attempt got no answer from BankersRealm (interrupted mid-call)");
			return;
		}

		// Committed, atomic claim: bumps the attempt counter and clears the last outcome before the
		// remote call goes out, so a crash mid-call still counts (and is detected above next tick).
		var claimed = repository.claimForDisbursement(invoice.getId(), InvoiceStatus.SUBMITTED,
				List.of(InvoiceStatus.BANK_APPROVED, InvoiceStatus.SUBMITTED));
		if (claimed == 0) {
			return; // the row moved out of a claimable status under us — nothing to do
		}
		invoice = repository.findById(invoice.getId()).orElse(null);
		if (invoice == null) {
			return;
		}

		var supplierOptional = participantService.get(invoice.getClientId())
				.filter(p -> StringUtils.hasText(p.getBankClientId()));

		if (supplierOptional.isEmpty()) {
			// counts as an attempt (the claim already bumped the counter), so a never-configured
			// supplier lands in terminal ERROR at the cap instead of retrying forever
			recordDisbursementFailure(invoice,
					"Supplier has no BR client ID configured — set it on the Invoice Discounting tab");
			return;
		}

		TransactionDto response;
		try {
			response = overdraftFacilityService.disburse(invoice, supplierOptional.get());
		} catch (Exception exception) {
			// No response at all — the one-call BR chain may have run to completion (including the
			// settlement transfer) with the answer lost in transit. Only a definitive BR failure
			// response is safe to retry; an unknown outcome is not.
			log.error("BR gave no answer for invoice {} disbursement attempt {}",
					invoice.getReference(), invoice.getDisbursementAttempts(), exception);
			parkOutcomeUnknown(invoice, "No response from BankersRealm — the disbursement may have executed");
			return;
		}

		// persist resume ids regardless of outcome — a retry must skip completed BR stages
		var invoiceRef = invoice;
		overdraftFacilityService.readDetails(response).ifPresent(details -> {
			if (StringUtils.hasText(details.getApplicationId())) {
				invoiceRef.setExternalReference(details.getApplicationId());
			}
			if (StringUtils.hasText(details.getLoanAccountId())) {
				invoiceRef.setLoanAccount(details.getLoanAccountId());
			}
			invoiceRef.setExternalStatus(details.isSanctioned() ? BR_STAGE_SANCTIONED : BR_STAGE_APPLIED);
		});

		if (TransactionUtil.isSuccessful(response)) {
			invoice.setStatus(InvoiceStatus.DISBURSED);
			invoice.setDisbursedAt(LocalDateTime.now());
			invoice.setDisbursedAmount(invoice.resolveDisbursementAmount());
			invoice.setDisbursementReference(response.getUpstreamReference());
			invoice.setResponseCode(response.getResponseCode());
			invoice.setResponseDescription("Funds disbursed to settlement account");
			repository.saveAndFlush(invoice);

			log.info("Invoice {} disbursed — amount: {} reference: {}", invoice.getReference(),
					invoice.getDisbursedAmount(), invoice.getDisbursementReference());

			recordDisbursementOutcome(invoice, true, null);
			notifyClientOfDisbursement(invoice);
		} else {
			// BR answered and said no: it is the authority that the transfer did NOT complete, and
			// its resume markers skip whatever did — this is the one failure shape a retry is safe on.
			recordDisbursementFailure(invoice, StringUtils.hasText(response.getResponseDescription())
					? response.getResponseDescription() : "BankersRealm disbursement failed");
		}
	}

	/**
	 * Terminal parking for an attempt whose outcome is UNKNOWN — BR may or may not have moved the
	 * money. Deliberately NOT a retry (retrying an executed transfer pays the supplier twice) and
	 * deliberately terminal even below the attempt cap: the cap governs definitive failures, not
	 * ambiguity. The credit team reconciles against BR; if no money moved, the client resubmits
	 * (terminal ERROR frees the invoice number).
	 */
	private void parkOutcomeUnknown(Invoice invoice, String reason) {

		invoice.setStatus(InvoiceStatus.ERROR);
		invoice.setResponseDescription(reason + " — verify at BankersRealm before re-driving");
		repository.saveAndFlush(invoice);

		log.error("Invoice {} parked after disbursement attempt {} with UNKNOWN outcome: {}",
				invoice.getReference(), invoice.getDisbursementAttempts(), reason);

		recordDisbursementOutcome(invoice, false, invoice.getResponseDescription());
	}

	private void recordDisbursementFailure(Invoice invoice, String reason) {

		invoice.setResponseDescription(reason);

		if (invoice.getDisbursementAttempts() >= serviceConfig.getInvoiceDisbursementMaxAttempts()) {
			// terminal — ops investigate with the persisted resume ids; BO can see the reason
			invoice.setStatus(InvoiceStatus.ERROR);
			log.error("Invoice {} disbursement abandoned after {} attempts: {}",
					invoice.getReference(), invoice.getDisbursementAttempts(), reason);
		} else {
			log.warn("Invoice {} disbursement attempt {} failed (will retry): {}",
					invoice.getReference(), invoice.getDisbursementAttempts(), reason);
		}

		repository.saveAndFlush(invoice);

		recordDisbursementOutcome(invoice, false, reason);
	}

	/**
	 * Records whether the bank's money actually reached the supplier. Disbursement is the only step in
	 * the invoice lifecycle that MOVES funds, and it runs on the scheduled-job thread — where there is
	 * no logged-in user for the publisher to capture — so the client is named explicitly. Every failed
	 * attempt is recorded, not just the final one: the retry count is how "the bank tried three times"
	 * becomes visible instead of a single terminal ERROR with no history behind it.
	 */
	private void recordDisbursementOutcome(Invoice invoice, boolean succeeded, String reason) {

		var event = AuditEvent.builder()
				.action(succeeded ? AuditAction.INVOICE_DISCOUNTING_DISBURSED
						: AuditAction.INVOICE_DISCOUNTING_DISBURSEMENT_FAILED)
				.result(succeeded ? AuditResult.SUCCESS : AuditResult.FAILURE)
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(invoice.getId())
				.participantId(invoice.getClientId())
				.failureReason(reason)
				.details(invoiceDetails(invoice))
				.build();

		event.with("attempt", invoice.getDisbursementAttempts());

		if (succeeded) {
			event.with("disbursedAmount", invoice.getDisbursedAmount());
			event.with("disbursementReference", invoice.getDisbursementReference());
			event.with("loanAccount", invoice.getLoanAccount());
		} else {
			// The difference between "we will try again" and "we have given up" is the whole reason ops
			// look at this record, so it is stated rather than inferred from the attempt count.
			event.with("abandoned", InvoiceStatus.ERROR == invoice.getStatus());
		}

		auditEventPublisher.publish(event);
	}

	private void notifyClientOfDisbursement(Invoice invoice) {

		var initiatorOptional = userService.get(invoice.getInitiatedBy());

		if (initiatorOptional.isPresent()) {
			var subject = String.format("Your Invoice Has Been Disbursed | %s", invoice.getReference());
			var content = getDisbursedEmailBody(invoice);
			notificationService.sendEmail(
					new String[]{initiatorOptional.get().getEmail()}, subject, content, true);
		}
	}

	private void sendBoReviewNotification(Invoice invoice) {

		var recipients = serviceConfig.getInvoiceReviewNotificationRecipients();
		var ccRecipients = serviceConfig.getInvoiceReviewNotificationCcRecipients();

		if (recipients.isEmpty() && ccRecipients.isEmpty()) {
			log.warn("No BO review notification recipients configured for invoice: {}", invoice.getReference());
			return;
		}

		var subject = String.format("Invoice Discounting Pending Review - %s", invoice.getReference());
		var content = getBoReviewNotificationEmailBody(invoice);

		if (!recipients.isEmpty()) {
			notificationService.sendEmail(
					recipients.toArray(String[]::new),
					ccRecipients.toArray(String[]::new),
					subject,
					content,
					true
			);
		} else {
			notificationService.sendEmail(
					ccRecipients.toArray(String[]::new),
					subject,
					content,
					true
			);
		}

		log.info("Sent BO review notification for invoice: {} to {} recipients",
				invoice.getReference(), recipients.size() + ccRecipients.size());
	}

	private void notifyClientOfBoApproval(Invoice invoice) {

		var initiatorOptional = userService.get(invoice.getInitiatedBy());

		if (initiatorOptional.isPresent()) {
			var subject = String.format("Your Invoice Has Been Approved | %s",
					invoice.getReference());
			var content = getBoApprovalEmailBody(invoice);
			notificationService.sendEmail(
					new String[]{initiatorOptional.get().getEmail()}, subject, content, true);
		}
	}

	private void notifyClientOfBoRejection(Invoice invoice) {

		var initiatorOptional = userService.get(invoice.getInitiatedBy());

		if (initiatorOptional.isPresent()) {
			var subject = String.format("Your Invoice Has Been Rejected by Back Office | %s",
					invoice.getReference());
			var content = getBoRejectionEmailBody(invoice);
			notificationService.sendEmail(
					new String[]{initiatorOptional.get().getEmail()}, subject, content, true);
		}
	}

	private void notifyClientOfHold(Invoice invoice) {

		var initiatorOptional = userService.get(invoice.getInitiatedBy());

		if (initiatorOptional.isPresent()) {
			var subject = String.format("Your Invoice Has Been Placed On Hold | %s",
					invoice.getReference());
			var content = getHoldEmailBody(invoice);
			notificationService.sendEmail(
					new String[]{initiatorOptional.get().getEmail()}, subject, content, true);
		}
	}

	private void notifyClientOfHoldRelease(Invoice invoice) {

		var initiatorOptional = userService.get(invoice.getInitiatedBy());

		if (initiatorOptional.isPresent()) {
			var subject = String.format("Your Invoice Has Been Released From Hold | %s",
					invoice.getReference());
			var content = getHoldReleaseEmailBody(invoice);
			notificationService.sendEmail(
					new String[]{initiatorOptional.get().getEmail()}, subject, content, true);
		}
	}

	private void notifyInitiatorOfRejection(Invoice invoice) {

		var initiatorOptional = userService.get(invoice.getInitiatedBy());

		if (initiatorOptional.isPresent()) {
			var subject = String.format("Your Invoice Has Been Rejected on Online Banking | %s [%s]",
					WebUtil.getParticipantName(), invoice.getReference());
			var content = getRejectedEmailBody(invoice);
			notificationService.sendEmail(
					new String[]{initiatorOptional.get().getEmail()}, subject, content, true);
		}
	}

	// --- Email templates ---

	private String getApprovalRequiredEmailBody(Invoice invoice, String customerName) {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;padding-top:20px;" +
				"font-family:Verdana'>Good day,<br/><br/>" +
				"An invoice discounting request requires your approval. Please review the details below:" +
				String.format("<h4>Customer: %s</h4>", escapeEmailHtml(customerName)) +
				String.format("<h4>Reference: %s</h4>", invoice.getReference()) +
				String.format("<h4>Invoice Number: %s</h4>", escapeEmailHtml(invoice.getInvoiceNumber())) +
				String.format("<h4>Amount: %s</h4>", WebUtil.formatAmount(invoice.getAmount(),
						String.valueOf(invoice.getCurrency()))) +
				String.format("<h4>Debtor: %s</h4>", escapeEmailHtml(invoice.getDebtorName())) +
				String.format("<h4>Due Date: %s</h4>", invoice.getDueDate()) +
				"<br/><p>Please login to the online banking portal to approve or reject this request.</p>" +
				"<br/><p>For your security, do not share your login credentials or any verification codes with " +
				"anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	private String getBoReviewNotificationEmailBody(Invoice invoice) {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;padding-top:20px;" +
				"font-family:Verdana'>Good day,<br/><br/>" +
				"An invoice discounting request has been approved by the client and requires back office review:" +
				String.format("<h4>Corporate: %s</h4>", escapeEmailHtml(invoice.getSupplierName())) +
				String.format("<h4>Reference: %s</h4>", invoice.getReference()) +
				String.format("<h4>Invoice Number: %s</h4>", escapeEmailHtml(invoice.getInvoiceNumber())) +
				String.format("<h4>Amount: %s</h4>", WebUtil.formatAmount(invoice.getAmount(),
						String.valueOf(invoice.getCurrency()))) +
				String.format("<h4>Currency: %s</h4>", invoice.getCurrency()) +
				String.format("<h4>Debtor: %s</h4>", escapeEmailHtml(invoice.getDebtorName())) +
				String.format("<h4>Due Date: %s</h4>", invoice.getDueDate()) +
				"<br/><p>Please login to the back office portal to review this invoice.</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	private String getRejectedEmailBody(Invoice invoice) {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;padding-top:20px;" +
				"font-family:Verdana'>Good day,<br/><br/>" +
				"Your invoice discounting request has been rejected. See details below:" +
				String.format("<h4>Reference: %s</h4>", invoice.getReference()) +
				String.format("<h4>Invoice Number: %s</h4>", escapeEmailHtml(invoice.getInvoiceNumber())) +
				String.format("<h4>Amount: %s</h4>", WebUtil.formatAmount(invoice.getAmount(),
						String.valueOf(invoice.getCurrency()))) +
				String.format("<h4>Debtor: %s</h4>", escapeEmailHtml(invoice.getDebtorName())) +
				String.format("<h4>Reason for Rejection: %s</h4>",
						StringUtils.hasText(invoice.getRejectedReason())
								? escapeEmailHtml(invoice.getRejectedReason()) : "No reason provided") +
				"<br/><p>For your security, do not share your login credentials or any verification codes with " +
				"anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	private String getBoApprovalEmailBody(Invoice invoice) {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;padding-top:20px;" +
				"font-family:Verdana'>Good day,<br/><br/>" +
				"Your invoice discounting request has been approved by back office. See details below:" +
				String.format("<h4>Reference: %s</h4>", invoice.getReference()) +
				String.format("<h4>Invoice Number: %s</h4>", escapeEmailHtml(invoice.getInvoiceNumber())) +
				String.format("<h4>Original Amount: %s</h4>", WebUtil.formatAmount(invoice.getAmount(),
						String.valueOf(invoice.getCurrency()))) +
				String.format("<h4>Approved Amount: %s</h4>", WebUtil.formatAmount(invoice.getApprovedAmount(),
						String.valueOf(invoice.getCurrency()))) +
				String.format("<h4>Debtor: %s</h4>", escapeEmailHtml(invoice.getDebtorName())) +
				"<br/><p>The invoice will now proceed to the next stage of processing.</p>" +
				"<br/><p>For your security, do not share your login credentials or any verification codes with " +
				"anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	private String getDisbursedEmailBody(Invoice invoice) {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;padding-top:20px;" +
				"font-family:Verdana'>Good day,<br/><br/>" +
				"Funds for your discounted invoice have been credited to your settlement account. See details below:" +
				String.format("<h4>Reference: %s</h4>", invoice.getReference()) +
				String.format("<h4>Invoice Number: %s</h4>", escapeEmailHtml(invoice.getInvoiceNumber())) +
				String.format("<h4>Disbursed Amount: %s</h4>", WebUtil.formatAmount(invoice.getDisbursedAmount(),
						String.valueOf(invoice.getCurrency()))) +
				String.format("<h4>Settlement Account: %s</h4>",
						maskAccountNumber(invoice.getSettlementAccount(), '*')) +
				String.format("<h4>Debtor: %s</h4>", escapeEmailHtml(invoice.getDebtorName())) +
				"<br/><p>Per the accepted recourse terms, your organisation remains liable for repayment " +
				"if the debtor has not paid by the invoice due date.</p>" +
				"<br/><p>For your security, do not share your login credentials or any verification codes with " +
				"anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	private String getBoRejectionEmailBody(Invoice invoice) {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;padding-top:20px;" +
				"font-family:Verdana'>Good day,<br/><br/>" +
				"Your invoice discounting request has been rejected by the back office. See details below:" +
				String.format("<h4>Reference: %s</h4>", invoice.getReference()) +
				String.format("<h4>Invoice Number: %s</h4>", escapeEmailHtml(invoice.getInvoiceNumber())) +
				String.format("<h4>Amount: %s</h4>", WebUtil.formatAmount(invoice.getAmount(),
						String.valueOf(invoice.getCurrency()))) +
				String.format("<h4>Debtor: %s</h4>", escapeEmailHtml(invoice.getDebtorName())) +
				String.format("<h4>Reason for Rejection: %s</h4>",
						StringUtils.hasText(invoice.getBoRejectedReason())
								? escapeEmailHtml(invoice.getBoRejectedReason()) : "No reason provided") +
				"<br/><p>For your security, do not share your login credentials or any verification codes with " +
				"anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	private String getHoldEmailBody(Invoice invoice) {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;padding-top:20px;" +
				"font-family:Verdana'>Good day,<br/><br/>" +
				"Your invoice discounting request has been placed on hold by the back office. " +
				"Additional documentation or clarification may be required before the review can proceed:" +
				String.format("<h4>Reference: %s</h4>", invoice.getReference()) +
				String.format("<h4>Invoice Number: %s</h4>", escapeEmailHtml(invoice.getInvoiceNumber())) +
				String.format("<h4>Amount: %s</h4>", WebUtil.formatAmount(invoice.getAmount(),
						String.valueOf(invoice.getCurrency()))) +
				String.format("<h4>Debtor: %s</h4>", escapeEmailHtml(invoice.getDebtorName())) +
				String.format("<h4>Reason for Hold: %s</h4>",
						StringUtils.hasText(invoice.getHoldReason())
								? escapeEmailHtml(invoice.getHoldReason()) : "No reason provided") +
				"<br/><p>Please contact your relationship manager for the next steps. " +
				"You will receive a follow-up notification once the review resumes.</p>" +
				"<br/><p>For your security, do not share your login credentials or any verification codes with " +
				"anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	private String getHoldReleaseEmailBody(Invoice invoice) {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;padding-top:20px;" +
				"font-family:Verdana'>Good day,<br/><br/>" +
				"Your invoice discounting request has been released from hold and is now back in review:" +
				String.format("<h4>Reference: %s</h4>", invoice.getReference()) +
				String.format("<h4>Invoice Number: %s</h4>", escapeEmailHtml(invoice.getInvoiceNumber())) +
				String.format("<h4>Amount: %s</h4>", WebUtil.formatAmount(invoice.getAmount(),
						String.valueOf(invoice.getCurrency()))) +
				String.format("<h4>Debtor: %s</h4>", escapeEmailHtml(invoice.getDebtorName())) +
				"<br/><p>You will be notified once the review is complete.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}
}
