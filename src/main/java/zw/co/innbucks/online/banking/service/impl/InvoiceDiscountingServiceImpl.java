package zw.co.innbucks.online.banking.service.impl;

import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.cp.lock.FencedLock;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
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
import zw.co.innbucks.online.banking.domain.dto.AttachmentDto;
import zw.co.innbucks.online.banking.domain.dto.OverdraftFacilityDetailsDto;
import zw.co.innbucks.online.banking.domain.dto.DebtorOptionDto;
import zw.co.innbucks.online.banking.domain.dto.FacilityHeadroomDto;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.RecipientList;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.enums.DisbursementStage;
import zw.co.innbucks.online.banking.domain.enums.InvoiceDecisionParty;
import zw.co.innbucks.online.banking.domain.enums.InvoiceReportCsvHeader;
import zw.co.innbucks.online.banking.domain.enums.InvoiceStatus;
import zw.co.innbucks.online.banking.domain.enums.OwnerType;
import zw.co.innbucks.online.banking.domain.enums.ReviewEventType;
import zw.co.innbucks.online.banking.domain.enums.ReviewResourceType;
import zw.co.innbucks.online.banking.domain.enums.ReviewVisibility;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.Attachment;
import zw.co.innbucks.online.banking.domain.model.Invoice;
import zw.co.innbucks.online.banking.domain.model.InvoiceDiscountingFacility;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.repository.InvoiceRepository;
import zw.co.innbucks.core.util.TransactionUtil;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AttachmentService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.BackOfficeReviewService;
import zw.co.innbucks.online.banking.service.OverdraftFacilityService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.DebtorSupplierService;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingFacilityService;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.util.FileUtils;
import zw.co.innbucks.online.banking.util.ServiceUtils;
import zw.co.innbucks.online.banking.util.WebUtil;

import static zw.co.innbucks.core.util.Util.maskAccountNumber;
import static zw.co.innbucks.online.banking.util.ServiceUtils.escapeEmailHtml;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;
import java.time.temporal.ChronoUnit;
import java.util.stream.Stream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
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

	/** Every audit record about an invoice names it the same way. */
	private static final String AUDIT_RESOURCE_TYPE = "Invoice";

	// Indicative-pricing arithmetic. MathContext (not a fixed scale) on the divisions: a plain
	// BigDecimal.divide on a non-terminating quotient — 1/3 of a year, say — throws ArithmeticException,
	// and a submission is not the place to find that out. Money is rounded to 2dp at the end.
	private static final BigDecimal PERCENT_DIVISOR = BigDecimal.valueOf(100);
	private static final BigDecimal DAYS_IN_YEAR    = BigDecimal.valueOf(365);
	private static final MathContext PRICING_MATH   = new MathContext(12, RoundingMode.HALF_UP);

	/** Hard ceiling on one export. Reached, the CSV says so — a silently truncated extract lies. */
	static final int EXPORT_MAX_ROWS = 50_000;
	private static final int EXPORT_PAGE_SIZE = 500;

	// Month names are pinned rather than taken from the locale. Java's CLDR data abbreviates
	// September as "Sept" for English, while every screen in the app renders it "Sep" (moment's
	// "DD MMM YYYY"). An export column that disagrees with the screen it was exported from is the
	// kind of drift someone eventually reconciles by hand.
	private static final Map<Long, String> CSV_MONTHS = Map.ofEntries(
			Map.entry(1L, "Jan"), Map.entry(2L, "Feb"), Map.entry(3L, "Mar"), Map.entry(4L, "Apr"),
			Map.entry(5L, "May"), Map.entry(6L, "Jun"), Map.entry(7L, "Jul"), Map.entry(8L, "Aug"),
			Map.entry(9L, "Sep"), Map.entry(10L, "Oct"), Map.entry(11L, "Nov"), Map.entry(12L, "Dec"));

	private static final DateTimeFormatter CSV_DATE_FORMAT = new DateTimeFormatterBuilder()
			.appendPattern("dd ").appendText(ChronoField.MONTH_OF_YEAR, CSV_MONTHS)
			.appendPattern(" yyyy HH:mm").toFormatter();
	private static final DateTimeFormatter CSV_DAY_FORMAT = new DateTimeFormatterBuilder()
			.appendPattern("dd ").appendText(ChronoField.MONTH_OF_YEAR, CSV_MONTHS)
			.appendPattern(" yyyy").toFormatter();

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
	protected final BackOfficeReviewService backOfficeReviewService;
	protected final DebtorSupplierService   debtorSupplierService;
	protected final InvoiceDiscountingFacilityService facilityService;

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
		var facility = facilityService.getOrNew(participant.getId());
		if (!facility.isSupplierEnabled()) {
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
		var debtorFacility = facilityService.getOrNew(debtorParticipant.getId());

		if (!debtorFacility.isDebtorEnabled()) {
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

		// The anchor's approved supplier list gates submission: the debtor told the bank which suppliers
		// it will accept invoices from, and an invoice from anyone else is one the anchor never agreed
		// to confirm. The picker only offers listed debtors, so this is the server-side half of that.
		if (!debtorSupplierService.isApprovedSupplier(debtorParticipant.getId(), invoice.getClientId())) {
			log.warn("Supplier [{}] is not on debtor [{}]'s approved supplier list, requestedBy: {}",
					invoice.getClientId(), debtorParticipant.getId(), WebUtil.getUserFullName());
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription("Your organisation is not on this debtor's approved supplier list")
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

		// The settlement account may never be the supplier's OD (facility) account itself: paying an OD
		// into itself is the self-transfer that has never paid a supplier, and the integration's guard
		// against it should never have to fire.
		if (StringUtils.hasText(facility.getBankFacilityAccount())
				&& facility.getBankFacilityAccount().equals(settlementAccount.getAccountNumber())) {
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription("The settlement account cannot be the facility account")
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
		if (facility.getSupplierLimitExpiry() != null
				&& invoice.getDueDate().isAfter(facility.getSupplierLimitExpiry())) {
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription(String.format(
							"Invoice due date is after your facility limit expiry (%s). The bank cannot fund an invoice that matures after the facility expires",
							facility.getSupplierLimitExpiry()))
					.build();
		}

		// supplier-side limit (caps total exposure per supplier)
		if (facility.getSupplierLimit() != null) {
			var outstanding = repository.sumOutstandingAmountByClientId(
					invoice.getClientId(), TERMINAL_STATUSES);
			var projectedTotal = outstanding.add(invoice.getAmount());
			if (projectedTotal.compareTo(facility.getSupplierLimit()) > 0) {
				return ActionResponseDto.builder()
						.responseCode("06")
						.responseDescription("Supplier limit exceeded. Outstanding invoices plus this amount exceed your approved limit")
						.build();
			}
		}

		// debtor-side limit (caps what the bank will be owed by this debtor across all suppliers)
		if (debtorFacility.getDebtorLimit() != null) {
			var debtorOutstanding = repository.sumOutstandingAmountByDebtorParticipantId(
					invoice.getDebtorParticipantId(), TERMINAL_STATUSES);
			var projectedDebtorTotal = debtorOutstanding.add(invoice.getAmount());
			if (projectedDebtorTotal.compareTo(debtorFacility.getDebtorLimit()) > 0) {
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

		// Snapshot the supplier's OD (facility) account (validated as not the settlement account above): it
		// is what the disbursement raises the application on and pays OUT of, and it must be the account
		// credit captured for THIS supplier at the time — not whatever the facility holds when the
		// payout finally runs.
		if (StringUtils.hasText(facility.getBankFacilityAccount())) {
			invoice.setLoanAccount(facility.getBankFacilityAccount());
		}

		// snapshot the pricing the customer was quoted, before anything can change the supplier's rates
		snapshotPricing(invoice, facility);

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

			// The supplier's side is done. The invoice now goes to the DEBTOR for confirmation, and only
			// its confirmation puts the invoice in the bank's queue (see DebtorConfirmationHooks.approved).
			return requestDebtorConfirmation(invoice);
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
			invoice.setRejectedByParty(InvoiceDecisionParty.SUPPLIER);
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

		// validate status can be cancelled — up to and including the debtor's confirmation; once the
		// debtor has confirmed, the invoice is the bank's to decide
		if (InvoiceStatus.INITIATED != invoice.getStatus()
				&& InvoiceStatus.PARTIALLY_APPROVED != invoice.getStatus()
				&& InvoiceStatus.PENDING_DEBTOR_APPROVAL != invoice.getStatus()) {
			throw new ValidationException("The invoice is no longer eligible for cancellation");
		}

		// The anchor's confirmers were emailed to act on this invoice, so they are told it is gone.
		boolean debtorWasAsked = InvoiceStatus.PENDING_DEBTOR_APPROVAL == invoice.getStatus();

		invoice.setStatus(InvoiceStatus.CANCELLED);
		invoice.setResponseCode("02");
		invoice.setResponseDescription("Invoice cancelled by initiator");

		// invalidate queued action
		actionService.getActionByResource(invoiceId, WebUtil.getParticipantId())
				.ifPresent(action -> {
					action.setStatus(ActionStatus.CANCELLED);
					actionService.put(action);
				});

		// The debtor's confirmation is queued against the DEBTOR participant, so the supplier-scoped
		// lookup above never finds it — left alone it would sit live in the anchor's queue for an invoice
		// that no longer exists, and a confirmation of it would land on a CANCELLED row.
		cancelDebtorConfirmation(invoice);

		var cancelled = put(invoice);

		auditEventPublisher.publishSuccess(AuditAction.INVOICE_DISCOUNTING_CANCELLED, AUDIT_RESOURCE_TYPE,
				cancelled.getId(), invoiceDetails(cancelled));

		if (debtorWasAsked) {
			notifyDebtorOfWithdrawal(cancelled);
		}

		return cancelled;
	}

	// ─── The debtor's (anchor's) confirmation leg ────────────────────────

	/**
	 * Opens the debtor's confirmation of an invoice whose supplier-side approval just completed.
	 *
	 * <p>The action is queued against the DEBTOR participant (so the engine applies the debtor's own
	 * AuthType and notifies the debtor's users), with the SUPPLIER's initiator as {@code createdBy} — the
	 * maker≠checker check runs against that, and no debtor user can ever be it. It is marked
	 * system-initiated: the supplier's final approver, whose session this runs in, need not hold
	 * INITIATE_TRANSACTION, and nobody "initiates" this leg from a request.
	 *
	 * <p>A refusal by the debtor's approval rules — a TIERED anchor whose tiers do not cover the amount,
	 * or the initiator's pending-action cap — leaves the invoice resting in PENDING_DEBTOR_APPROVAL with
	 * NO queued action and the reason on the row. Deliberately not APPROVED (credit would review an
	 * invoice the debtor never saw) and not ERROR (the supplier's approvers already signed, and a
	 * resubmission would throw that away): credit fixes the anchor's rules and re-drives it from the
	 * back office ({@link #resendToDebtor}).
	 */
	private Invoice requestDebtorConfirmation(Invoice invoice) {

		invoice.setStatus(InvoiceStatus.PENDING_DEBTOR_APPROVAL);
		// the supplier's side is finished from here on — this is what lets the anchor and the bank see it
		if (invoice.getSupplierApprovedAt() == null) {
			invoice.setSupplierApprovedAt(LocalDateTime.now());
		}

		var queuedAction = QueuedAction.builder()
				.resourceId(invoice.getId())
				.status(ActionStatus.PENDING)
				.createdBy(invoice.getInitiatedBy())
				.action(Action.INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION)
				.clientId(invoice.getDebtorParticipantId())
				.systemInitiated(true)
				.build();

		ActionResponseDto actionResponse;
		try {
			// Amount-aware: a TIERED debtor resolves its tier from the invoice amount.
			actionResponse = authorizationService.initiateAction(
					queuedAction, invoice.getAmount(), invoice.getCurrency());
		} catch (Exception exception) {
			// The pending-action cap throws rather than answering; treat it as the refusal it is, or the
			// supplier's approval commits with the invoice half-moved and nothing queued anywhere.
			log.warn("Debtor confirmation for invoice {} refused: {}", invoice.getReference(),
					exception.getMessage());
			actionResponse = ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription(exception.getMessage())
					.build();
		}

		if (!"00".equalsIgnoreCase(actionResponse.getResponseCode())) {
			var reason = "The debtor's approval rules could not accept this invoice: "
					+ actionResponse.getResponseDescription();
			invoice.setResponseCode("06");
			invoice.setResponseDescription(reason);
			var parked = put(invoice);

			var details = invoiceDetails(parked);
			details.put("reason", actionResponse.getResponseDescription());
			auditEventPublisher.publishFailure(AuditAction.INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION_REQUESTED,
					reason, details);
			recordTimelineEvent(parked, ReviewEventType.NOTE, reason);
			notifyOfDebtorConfirmationRefusal(parked, actionResponse.getResponseDescription());
			return parked;
		}

		invoice.setResponseCode("003");
		invoice.setResponseDescription("Approved by your organisation and awaiting the debtor's confirmation");
		var pending = put(invoice);

		auditEventPublisher.publishSuccess(AuditAction.INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION_REQUESTED,
				AUDIT_RESOURCE_TYPE, pending.getId(), invoiceDetails(pending));

		notifyDebtorConfirmers(pending);

		return pending;
	}

	/** Cancels the debtor's live confirmation action, if there is one, when the invoice leaves the leg. */
	private void cancelDebtorConfirmation(Invoice invoice) {

		actionService.getActionByResource(invoice.getId(), invoice.getDebtorParticipantId())
				.filter(action -> Action.INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION == action.getAction())
				.filter(action -> ActionStatus.PENDING == action.getStatus()
						|| ActionStatus.PARTIALLY_APPROVED == action.getStatus())
				.ifPresent(action -> {
					action.setStatus(ActionStatus.CANCELLED);
					actionService.put(action);
				});
	}

	@Override
	@Transactional(readOnly = true)
	public Page<Invoice> getDebtorInvoices(String debtorParticipantId, String search, Pageable pageable) {
		if (StringUtils.hasText(search)) {
			return repository.searchByDebtorParticipantId(debtorParticipantId,
					ServiceUtils.escapeLikeWildcards(search), pageable);
		}
		return repository.findAllByDebtorParticipantId(debtorParticipantId, pageable);
	}

	@Override
	@Transactional(readOnly = true)
	public long countAwaitingDebtorConfirmation(String debtorParticipantId) {
		return repository.countByDebtorParticipantIdAndStatus(debtorParticipantId,
				InvoiceStatus.PENDING_DEBTOR_APPROVAL);
	}

	@Override
	@SneakyThrows
	@Transactional(readOnly = true)
	public Invoice getDebtorInvoice(String invoiceId) {
		// Scoped to the signed-in debtor, and only once the supplier's side is finished: an invoice
		// raised against anyone else, or still with the supplier's approvers, is simply not found.
		return repository.findVisibleByIdAndDebtorParticipantId(invoiceId, WebUtil.getParticipantId())
				.orElseThrow(() -> new ResourceNotFoundException("Invoice not found"));
	}

	@Override
	@SneakyThrows
	public ActionResponseDto initiateDebtorConfirmation(String invoiceId) {

		var invoice = getDebtorInvoice(invoiceId);

		if (InvoiceStatus.PENDING_DEBTOR_APPROVAL != invoice.getStatus()) {
			throw new ValidationException("The invoice is no longer awaiting your confirmation");
		}

		var queuedActionOptional = actionService.getActionByResource(invoice.getId(), WebUtil.getParticipantId())
				.filter(action -> Action.INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION == action.getAction());

		if (queuedActionOptional.isEmpty()) {
			// The leg is open but nothing is queued: the debtor's own approval rules refused it at the
			// time (see requestDebtorConfirmation). The bank re-drives it; the debtor cannot.
			log.warn("No debtor confirmation action for invoiceId: {} at debtor: {}, requestedBy: {}",
					invoice.getId(), WebUtil.getParticipantId(), WebUtil.getUserFullName());
			return ActionResponseDto.builder()
					.responseCode("06")
					.responseDescription("This invoice is waiting for the bank to resend it for confirmation")
					.build();
		}

		return authorizationService.initiateActionApproval(queuedActionOptional.get());
	}

	@Override
	public Invoice processDebtorConfirmation(ActionApprovalRequest request) {
		return approvalDelegator.process(request, new DebtorConfirmationHooks());
	}

	@Override
	@SneakyThrows
	@Transactional(readOnly = true)
	public List<AttachmentDto> getDebtorInvoiceDocuments(String invoiceId) {
		// The documents belong to the SUPPLIER's participant; the debtor asked to confirm the invoice is
		// the one other party with a legitimate need to read them, so the participant filter is lifted
		// here — but only for the invoice the debtor is scoped to.
		var invoice = getDebtorInvoice(invoiceId);
		return attachmentService.listFor(OwnerType.INVOICE, invoice.getId(), Optional.empty());
	}

	@Override
	@SneakyThrows
	@Transactional(readOnly = true)
	public Attachment getDebtorInvoiceDocument(String invoiceId, String attachmentId) {

		var invoice = getDebtorInvoice(invoiceId);
		var attachment = attachmentService.getForDownload(attachmentId, Optional.empty());

		// The attachment id alone must never widen the read past this invoice's own documents.
		if (OwnerType.INVOICE != attachment.getOwnerType()
				|| !invoice.getId().equals(attachment.getOwnerId())) {
			throw new ValidationException("You do not have access to this attachment");
		}
		return attachment;
	}

	@Override
	@SneakyThrows
	public Invoice resendToDebtor(String invoiceId) {

		var invoice = get(invoiceId)
				.orElseThrow(() -> new ResourceNotFoundException("Invoice not found"));

		if (InvoiceStatus.PENDING_DEBTOR_APPROVAL != invoice.getStatus()) {
			throw new ValidationException(
					"Invoice is not awaiting the debtor's confirmation. Current status: " + invoice.getStatus());
		}

		// Only a leg with NOTHING queued may be re-driven — a live action means the debtor simply has
		// not decided yet, and a second action would let one invoice be confirmed twice.
		var live = actionService.getActionByResource(invoice.getId(), invoice.getDebtorParticipantId())
				.filter(action -> Action.INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION == action.getAction())
				.filter(action -> ActionStatus.PENDING == action.getStatus()
						|| ActionStatus.PARTIALLY_APPROVED == action.getStatus());
		if (live.isPresent()) {
			throw new ValidationException("The debtor's confirmation is already queued and awaiting their decision");
		}

		log.info("Invoice {} resent to debtor {} by {}", invoice.getReference(), invoice.getDebtorName(),
				WebUtil.getUserFullName());
		recordTimelineEvent(invoice, ReviewEventType.NOTE,
				String.format("Resent to %s for confirmation by %s", invoice.getDebtorName(),
						WebUtil.getUserFullName()));

		return requestDebtorConfirmation(invoice);
	}

	/**
	 * The debtor's decision. Mirrors {@link ApprovalFlowHooks} for the supplier's leg, scoped to the
	 * DEBTOR participant throughout — the action was queued against it and the invoice is loaded by it.
	 * Confirmation is what puts the invoice in the bank's queue (APPROVED); a decline closes it.
	 */
	private final class DebtorConfirmationHooks implements ApprovalDelegator.Hooks<Invoice, Invoice> {

		@Override
		public Optional<QueuedAction> resolveAction(ActionApprovalRequest request) {
			if (ApprovalStatus.APPROVED == request.getStatus()) {
				return actionService.get(request.getActionId())
						.filter(action -> Action.INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION == action.getAction());
			}
			return actionService.getActionByResource(request.getResourceId(), WebUtil.getParticipantId())
					.filter(action -> Action.INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION == action.getAction());
		}

		@Override
		public Optional<Invoice> loadResource(QueuedAction action, ActionApprovalRequest request) {
			return repository.findFirstByIdAndDebtorParticipantId(action.getResourceId(), WebUtil.getParticipantId());
		}

		@Override
		public boolean isEligible(Invoice invoice) {
			return InvoiceStatus.PENDING_DEBTOR_APPROVAL == invoice.getStatus();
		}

		@Override
		public Invoice actionNotFound(ActionApprovalRequest request) {
			log.warn("Failed to locate debtor confirmation for resourceId: {} at debtor: {}, requestedBy: {}",
					request.getResourceId(), WebUtil.getParticipantId(), WebUtil.getUserFullName());
			return Invoice.builder()
					.responseCode("04")
					.responseDescription("Failed to locate the invoice awaiting your confirmation")
					.build();
		}

		@Override
		public Invoice resourceNotFound(QueuedAction action) {
			log.warn("Failed to locate invoice with id: {} for debtor: {}, requestedBy: {}",
					action.getResourceId(), WebUtil.getParticipantId(), WebUtil.getUserFullName());
			return Invoice.builder()
					.responseCode("06")
					.responseDescription("Failed to locate the invoice awaiting your confirmation")
					.build();
		}

		@Override
		public Invoice notEligible(Invoice invoice) {
			log.warn("Attempted debtor confirmation on invoice {} in status {}", invoice.getId(), invoice.getStatus());
			return Invoice.builder()
					.responseCode("06")
					.responseDescription("The invoice is no longer awaiting your confirmation")
					.build();
		}

		@Override
		public Invoice approved(Invoice invoice, ActionApprovalRequest request, ActionResponseDto authResponse) {
			invoice.setDebtorConfirmedBy(WebUtil.prependCurrentUser(invoice.getDebtorConfirmedBy()));
			invoice.setStatus(InvoiceStatus.APPROVED);
			invoice.setResponseCode("00");
			invoice.setResponseDescription("Confirmed by the debtor and pending bank review");
			put(invoice);

			// The invoice has entered the bank's queue — its timeline opens here (recordTimelineEvent opens
			// the container on first append). One review per invoice; everything the bank does to it from
			// here appends to this row.
			recordTimelineEvent(invoice, ReviewEventType.NOTE,
					String.format("Confirmed by %s (%s)", invoice.getDebtorName(), WebUtil.getUserFullName()));

			sendBoReviewNotification(invoice);
			notifyInitiatorOfDebtorDecision(invoice, true);

			return invoice;
		}

		@Override
		public Invoice partiallyApproved(Invoice invoice, ActionResponseDto authResponse) {
			invoice.setDebtorConfirmedBy(WebUtil.prependCurrentUser(invoice.getDebtorConfirmedBy()));
			invoice.setResponseCode("01");
			invoice.setResponseDescription("Partially confirmed by the debtor and awaiting further confirmation");
			put(invoice);
			return invoice;
		}

		@Override
		public Invoice rejected(Invoice invoice, ActionApprovalRequest request, ActionResponseDto authResponse) {
			// Marked as the DEBTOR's refusal, so the supplier's page never reads it as one of its own
			// approvers declining. A decline closes the invoice; nothing is returned for resubmission.
			// The decider is PREPENDED — InvoiceMapper.mapForSupplier relies on it being the first entry.
			invoice.setRejectedBy(WebUtil.prependCurrentUser(invoice.getRejectedBy()));
			invoice.setRejectedByParty(InvoiceDecisionParty.DEBTOR);
			invoice.setRejectedReason(StringUtils.hasText(request.getMessage())
					? request.getMessage() : "No reason provided");
			invoice.setStatus(InvoiceStatus.REJECTED);
			invoice.setResponseCode(authResponse.getResponseCode());
			invoice.setResponseDescription("Declined by the debtor");
			put(invoice);

			notifyInitiatorOfDebtorDecision(invoice, false);

			return invoice;
		}

		@Override
		public Invoice unhandled(ActionResponseDto authResponse) {
			return Invoice.builder()
					.responseCode(authResponse.getResponseCode())
					.responseDescription(authResponse.getResponseDescription())
					.build();
		}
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
		if (!facilityService.isSupplierEnabled(participant.getId())) {
			throw new ValidationException("Invoice discounting is not enabled for your organisation");
		}

		// Only the anchors whose approved supplier list names this supplier — initiate() refuses any
		// other debtor, so offering one would be offering a submission that cannot succeed.
		var listedBy = debtorSupplierService.getDebtorIdsListing(participant.getId());

		// Slim projection ON PURPOSE — the dropdown needs id + name, and the full participant
		// carries the bank's per-debtor exposure limits, contact email and BR identifiers.
		return participantService.getEnabledDebtorsForClient(participant.getId()).stream()
				.filter(debtor -> listedBy.contains(debtor.getId()))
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
		var facility = facilityService.getOrNew(clientId);
		var supplierLimit = facility.getSupplierLimit();
		var limitExpiry = facility.getSupplierLimitExpiry();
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
	public Page<Invoice> getAllInvoices(String search, LocalDate from, LocalDate to, Pageable pageable) {
		return getInvoicesByStatus(null, search, from, to, pageable);
	}

	/**
	 * The bank's read of one invoice. An invoice still inside the supplier's own approval chain is
	 * the supplier's business and is not found here — the list never shows it, and the page must
	 * not be reachable by id either. Mirrors {@code InvoiceRepository.LEFT_SUPPLIER}.
	 */
	@Override
	@Transactional(readOnly = true)
	public Optional<Invoice> getForBackOffice(String invoiceId) {
		return get(invoiceId).filter(InvoiceDiscountingServiceImpl::hasLeftSupplier);
	}

	static boolean hasLeftSupplier(Invoice invoice) {
		var status = invoice.getStatus();
		if (status == InvoiceStatus.INITIATED || status == InvoiceStatus.PARTIALLY_APPROVED) {
			return false;
		}
		if (status == InvoiceStatus.CANCELLED || status == InvoiceStatus.REJECTED) {
			// a withdrawal or refusal that happened before the debtor leg opened never left the supplier;
			// a bank rejection predating the marker is told apart by who rejected it
			return invoice.getSupplierApprovedAt() != null || invoice.getBoRejectedBy() != null;
		}
		return true;
	}

	@Override
	public Page<Invoice> getInvoicesByStatus(InvoiceStatus status, String search, LocalDate from, LocalDate to,
			Pageable pageable) {

		return repository.searchBackOffice(status, likeTerm(search), startOfDay(from), dayAfter(to), pageable);
	}

	@Override
	@SneakyThrows
	public byte[] exportCsv(InvoiceStatus status, String search, LocalDate from, LocalDate to) {

		var out = new ByteArrayOutputStream();
		int written = 0;
		long totalMatching;

		try (var csvPrinter = new CSVPrinter(new PrintWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8)),
				// The comment marker exists solely for the truncation notice below.
				CSVFormat.DEFAULT.builder().setHeader(InvoiceReportCsvHeader.class).setCommentMarker('#').build())) {

			int page = 0;
			Page<Invoice> current;

			// Paged rather than one findAll: invoices are local, but a wide window on a growing table
			// is still the query that eventually holds the whole extract in memory at once.
			do {
				current = getInvoicesByStatus(status, search, from, to,
						PageRequest.of(page, EXPORT_PAGE_SIZE, Sort.by(Sort.Direction.DESC, "created")));
				totalMatching = current.getTotalElements();

				for (var invoice : current.getContent()) {
					if (written == EXPORT_MAX_ROWS) {
						break;
					}
					printRow(csvPrinter, invoice);
					written++;
				}
				page++;
			} while (written < EXPORT_MAX_ROWS && current.hasNext());

			if (written == EXPORT_MAX_ROWS && totalMatching > EXPORT_MAX_ROWS) {
				// NEVER truncate silently — the reader would take the file for the whole story.
				// Say it in the file itself AND in the log.
				csvPrinter.printComment(String.format(
						"TRUNCATED: showing the %d most recent of %d matching invoices. "
								+ "Narrow the filters to export the rest.", EXPORT_MAX_ROWS, totalMatching));
				log.warn("Invoice discounting export truncated at {} rows of {} matching invoices",
						EXPORT_MAX_ROWS, totalMatching);
			}
		}

		// The export leaves the building — a copy of client names and settlement accounts now exists
		// outside the system. Record it before handing the file over.
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("from", from);
		details.put("to", to);
		details.put("status", status);
		details.put("search", StringUtils.hasText(search) ? search.trim() : null);
		details.put("rows", written);
		details.put("matching", totalMatching);
		auditEventPublisher.publishSuccess(AuditAction.INVOICE_DISCOUNTING_EXPORTED,
				AUDIT_RESOURCE_TYPE, null, details);

		return out.toByteArray();
	}

	/**
	 * One CSV row, column-for-column with {@link InvoiceReportCsvHeader}. Every cell is routed
	 * through {@code sanitizeCsvValue} so client-entered free text (invoice numbers, supplier and
	 * debtor names) cannot smuggle a spreadsheet formula that executes when the credit team opens
	 * the file.
	 */
	private void printRow(CSVPrinter csvPrinter, Invoice invoice) throws IOException {

		csvPrinter.printRecord(Stream.of(
				invoice.getCreated() != null ? invoice.getCreated().format(CSV_DATE_FORMAT) : "",
				invoice.getInvoiceNumber(),
				invoice.getSupplierName(),
				invoice.getDebtorName(),
				invoice.getAmount(),
				invoice.getCurrency(),
				invoice.getStatus(),
				invoice.getDueDate() != null ? invoice.getDueDate().format(CSV_DAY_FORMAT) : "",
				invoice.getApprovedAmount(),
				invoice.getDisbursedAmount(),
				invoice.getDisbursementReference(),
				invoice.getDisbursedAt() != null ? invoice.getDisbursedAt().format(CSV_DATE_FORMAT) : "",
				invoice.getDisbursementAttempts(),
				invoice.getResponseDescription())
				.map(FileUtils::sanitizeCsvValue)
				.toArray());
	}

	@Override
	@Transactional(readOnly = true)
	public List<Invoice> getDisbursedBetween(LocalDateTime from, LocalDateTime to) {
		return repository.findAllByDisbursedAtGreaterThanEqualAndDisbursedAtLessThanOrderByDisbursedAtAsc(from, to);
	}

	@Override
	@SneakyThrows
	public byte[] disbursementRegisterCsv(List<Invoice> disbursed) {

		var out = new ByteArrayOutputStream();
		try (var csvPrinter = new CSVPrinter(new PrintWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8)),
				CSVFormat.DEFAULT.builder().setHeader("Date", "Supplier", "Invoice Number", "Amount Applied",
						"Charge Deducted", "Amount Paid", "Currency", "Status").build())) {

			for (var invoice : disbursed) {
				// Charge = the bank's own figure (v3), else what was applied for less what BR left. An invoice
				// paid before BR returned either shows no charge rather than an invented one.
				var applied = invoice.resolveDisbursementAmount();
				var charge = invoice.resolveBankCharge();
				csvPrinter.printRecord(Stream.of(
						invoice.getDisbursedAt() != null ? invoice.getDisbursedAt().format(CSV_DATE_FORMAT) : "",
						invoice.getSupplierName(),
						invoice.getInvoiceNumber(),
						applied,
						charge,
						invoice.getDisbursedAmount(),
						invoice.getCurrency(),
						invoice.getStatus())
						.map(FileUtils::sanitizeCsvValue)
						.toArray());
			}
		}
		return out.toByteArray();
	}

	/** A blank search box must reach the query as absent, not as an empty-string "contains". */
	private static String likeTerm(String search) {

		return StringUtils.hasText(search) ? ServiceUtils.escapeLikeWildcards(search) : null;
	}

	private static LocalDateTime startOfDay(LocalDate date) {

		return date == null ? null : date.atStartOfDay();
	}

	/** Half-open upper bound — see {@code InvoiceRepository.searchBackOffice}. */
	private static LocalDateTime dayAfter(LocalDate date) {

		return date == null ? null : date.plusDays(1).atStartOfDay();
	}

	@Override
	@SneakyThrows
	public Invoice boReview(String invoiceId) {

		var invoice = get(invoiceId)
				.orElseThrow(() -> new ResourceNotFoundException("Invoice not found"));

		if (invoice.getStatus() != InvoiceStatus.APPROVED) {
			throw new ValidationException("Invoice is not eligible for review. Current status: " + invoice.getStatus());
		}

		// The reviewer's first look is approve / hold / reject, nothing else. Approving at a LOWER amount
		// was removed with the anchor-led model: the debtor confirmed the invoice as raised, the bank's
		// charge is applied by BankersRealm at sanction, and a bank-side figure the supplier never saw
		// had nowhere honest to go. approvedAmount stays as a column for the invoices it was set on.
		invoice.setBoReviewedBy(WebUtil.getUserId());
		invoice.setBoReviewedByName(WebUtil.getUserFullName());
		invoice.setStatus(InvoiceStatus.PENDING_BANK_APPROVAL);

		log.info("Invoice {} reviewed by {}", invoice.getReference(), WebUtil.getUserFullName());

		var reviewed = put(invoice);

		auditEventPublisher.publishSuccess(AuditAction.INVOICE_DISCOUNTING_BANK_REVIEWED, AUDIT_RESOURCE_TYPE,
				reviewed.getId(), invoiceDetails(reviewed));

		recordTimelineEvent(reviewed, ReviewEventType.PROCESSED, String.format("Approved %s",
				WebUtil.formatAmount(reviewed.getAmount(), String.valueOf(reviewed.getCurrency()))));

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
		// Always the amount as raised: review no longer sets approvedAmount (see boReview).
		var amountToCheck = invoice.getAmount();
		var supplierLimit = facilityService.getOrNew(invoice.getClientId()).getSupplierLimit();
		if (supplierLimit != null) {
			var outstanding = repository.sumOutstandingAmountByClientId(
					invoice.getClientId(), TERMINAL_STATUSES);
			// exclude this invoice's own amount from outstanding (it's already counted)
			var outstandingExcludingSelf = outstanding.subtract(invoice.getAmount());
			var projectedTotal = outstandingExcludingSelf.add(amountToCheck);
			if (projectedTotal.compareTo(supplierLimit) > 0) {
				throw new ValidationException(
						"Supplier limit exceeded. Outstanding invoices plus the approved amount exceed the client's approved limit");
			}
		}

		// re-validate debtor exposure limit at approval time (amount may have changed since initiation)
		var debtorLimit = facilityService.getOrNew(invoice.getDebtorParticipantId()).getDebtorLimit();
		if (debtorLimit != null) {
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

		recordTimelineEvent(approved, ReviewEventType.APPROVED,
				String.format("Reviewed by %s", approved.getBoReviewedByName()));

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

		recordTimelineEvent(rejected, ReviewEventType.REJECTED, reason);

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

		recordTimelineEvent(held, ReviewEventType.HELD, reason);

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

		recordTimelineEvent(released, ReviewEventType.HOLD_RELEASED, null);

		return released;
	}

	@Override
	@SneakyThrows
	public Invoice retryDisbursement(String invoiceId, String reason, boolean verifiedAtBank) {

		var invoice = repository.findById(invoiceId)
				.orElseThrow(() -> new ResourceNotFoundException("Failed to locate linked invoice"));

		if (InvoiceStatus.ERROR != invoice.getStatus()) {
			throw new ValidationException("Only failed invoices can be retried");
		}

		// ERROR is written in two very different places: by the disbursement job once the bank has
		// approved, and by initiate() when the client's own approval engine refuses the submission
		// (a TIERED supplier whose tiers do not cover the amount, for one). The second kind was never
		// approved by anyone, so re-driving it would pay out an invoice no client approver and no
		// credit officer ever agreed to. Bank approval is the only thing that makes a payout owed.
		if (!StringUtils.hasText(invoice.getBoApprovedBy())) {
			auditEventPublisher.publishDenied(AuditAction.INVOICE_DISCOUNTING_DISBURSEMENT_RETRY_REQUESTED,
					"Retry attempted on an invoice that was never approved", invoiceDetails(invoice));
			throw new ValidationException(
					"This invoice failed before it was approved, so there is no payout to retry. "
							+ "The supplier needs to submit it again.");
		}

		// The double-pay guard. BR may already have credited the supplier on the attempt that got no
		// answer, and nothing in this system can tell — only a human looking at BankersRealm can. A
		// blind retry here is the one way this feature loses the bank money, so it is refused
		// outright rather than warned about.
		if (invoice.isDisbursementOutcomeUnknown() && !verifiedAtBank) {
			auditEventPublisher.publishDenied(AuditAction.INVOICE_DISCOUNTING_DISBURSEMENT_RETRY_REQUESTED,
					"Retry attempted without confirming at BankersRealm that no funds moved",
					invoiceDetails(invoice));
			throw new ValidationException(
					"Verify at Bankers Realm that no funds moved, then confirm to retry.");
		}

		if (!StringUtils.hasText(reason)) {
			throw new ValidationException("A reason is required to retry a disbursement");
		}
		if (reason.trim().length() > 500) {
			throw new ValidationException("The reason must be 500 characters or fewer");
		}

		var attemptsBefore = invoice.getDisbursementAttempts();

		invoice.setStatus(InvoiceStatus.SUBMITTED);
		invoice.setDisbursementAttempts(0);
		invoice.setDisbursementOutcomeUnknown(false);
		// ⚠ NEVER leave this blank. processDisbursement reads SUBMITTED + no responseDescription as
		// an attempt that died mid-call and instantly re-parks the invoice — a retry that clears it
		// looks, to the very next poll, exactly like the failure it was meant to undo.
		invoice.setResponseDescription(String.format("Retry requested by %s: %s",
				WebUtil.getUserFullName(), reason.trim()));

		var retried = put(invoice);

		log.info("Invoice {} disbursement retry requested by {} after {} attempts",
				retried.getReference(), WebUtil.getUserFullName(), attemptsBefore);

		// Published on the CALLER's thread — the officer who authorised the re-drive is in context
		// here and nowhere downstream; the scheduled job that acts on it has no user at all.
		var details = invoiceDetails(retried);
		details.put("reason", reason.trim());
		details.put("attemptsBefore", attemptsBefore);
		details.put("verifiedAtBank", verifiedAtBank);
		auditEventPublisher.publishSuccess(AuditAction.INVOICE_DISCOUNTING_DISBURSEMENT_RETRY_REQUESTED,
				AUDIT_RESOURCE_TYPE, retried.getId(), details);

		recordTimelineEvent(retried, ReviewEventType.RETRY_REQUESTED, reason.trim());

		return retried;
	}

	/**
	 * Opens the invoice's one review row — the timeline container the bank-side legs append to.
	 * <p>
	 * For an invoice the review row's own {@code status} is NOT authoritative: the Invoice's
	 * status is, and every bank action below is recorded with {@code recordEvent} (append-only, no
	 * state transition) rather than by driving the review state machine. Driving it would run a
	 * SECOND maker-checker check over the same two people this service already checks, and an
	 * invoice reviewed before this change would then be refused at approval — a live money-path
	 * regression in exchange for a status nothing reads.
	 */
	private void openReviewTimeline(Invoice invoice) {

		try {
			// Idempotent: also called lazily on the first appended event, for invoices that reached the
			// bank's queue before this timeline existed. Checked rather than caught — openReview throws
			// on a duplicate, and a throw inside an active transaction poisons it whether or not the
			// caller catches.
			if (backOfficeReviewService.findByResource(ReviewResourceType.INVOICE_DISCOUNTING, invoice.getId())
					.isPresent()) {
				return;
			}

			backOfficeReviewService.openReview(ReviewResourceType.INVOICE_DISCOUNTING, invoice.getId(),
					invoice.getClientId(), invoice.getSupplierName(), invoice.getReference());
		} catch (Exception exception) {
			log.error("Failed to open review timeline for invoice: {}", invoice.getReference(), exception);
		}
	}

	/**
	 * Appends one timeline event. All invoice disbursement events are INTERNAL — the client's own
	 * invoice pages do not render this trail.
	 * <p>
	 * Swallowing is deliberate and load-bearing: this is called from the disbursement loop, which
	 * moves money. A timeline write must never abort a disbursement cycle, and a throw here would
	 * also poison an enclosing transaction even where the caller catches it.
	 */
	private void recordTimelineEvent(Invoice invoice, ReviewEventType eventType, String message) {

		try {
			// recordEvent is a deliberate no-op when there is no review row to append to — and every
			// invoice that entered the bank's queue before this timeline shipped has none. Those are
			// exactly the invoices this recovery flow exists for, so without opening the container
			// here their retries, failures and disbursements would record nothing, permanently.
			// A timeline that starts late is honest; one that never starts is a missing record.
			openReviewTimeline(invoice);

			backOfficeReviewService.recordEvent(ReviewResourceType.INVOICE_DISCOUNTING, invoice.getId(),
					eventType, message, ReviewVisibility.INTERNAL);
		} catch (Exception exception) {
			log.error("Failed to record {} timeline event for invoice: {}",
					eventType, invoice.getReference(), exception);
		}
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

		var supplierFacility = facilityService.getOrNew(invoice.getClientId());

		if (!StringUtils.hasText(supplierFacility.getBankClientId())) {
			// counts as an attempt (the claim already bumped the counter), so a never-configured
			// supplier lands in terminal ERROR at the cap instead of retrying forever
			recordDisbursementFailure(invoice,
					"Supplier has no BR client ID configured — set it on the Invoice Discounting tab");
			return;
		}

		// An invoice raised before the facility account was captured carries none: take the supplier's
		// CURRENT one, else park. NEVER send nothing — the integration used to fall back to the
		// settlement account, and an OD paying into itself is the self-transfer that has never paid
		// a supplier.
		if (!StringUtils.hasText(invoice.getLoanAccount())) {
			var facilityAccount = supplierFacility.getBankFacilityAccount();
			if (!StringUtils.hasText(facilityAccount)) {
				recordDisbursementFailure(invoice,
						"Facility account not set — capture it under Invoice Discounting on the client");
				return;
			}
			invoice.setLoanAccount(facilityAccount);
		}

		TransactionDto response;
		try {
			response = overdraftFacilityService.disburse(invoice, supplierFacility);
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
				invoiceRef.setBankApplicationId(details.getApplicationId());
			}
			if (StringUtils.hasText(details.getLoanAccountId())) {
				invoiceRef.setLoanAccount(details.getLoanAccountId());
			}
			invoiceRef.setDisbursementStage(details.isSanctioned()
					? DisbursementStage.SANCTIONED : DisbursementStage.APPLIED);
			// the sanction's read-back survives whatever the transfer then did — a retry after a failed
			// transfer needs the balance BR already left on the application
			if (details.getApprovedLimit() != null) {
				invoiceRef.setBankApprovedLimit(details.getApprovedLimit());
			}
			if (details.getChargeAmount() != null) {
				invoiceRef.setBankChargeAmount(details.getChargeAmount());
			}
			if (details.getAvailableBalance() != null) {
				invoiceRef.setBankAvailableBalance(details.getAvailableBalance());
			}
			if (details.getNetDisbursementAmount() != null) {
				invoiceRef.setBankNetDisbursementAmount(details.getNetDisbursementAmount());
			}
		});

		if (TransactionUtil.isSuccessful(response)) {
			invoice.setStatus(InvoiceStatus.DISBURSED);
			invoice.setDisbursedAt(LocalDateTime.now());
			// What was transferred is THIS application's net after the bank's charge (D4, v3
			// NetDisbursementAmount); a v2 integration only returned the account balance, and the gross
			// is the last fallback for one that returned nothing.
			var transferred = overdraftFacilityService.readDetails(response).map(OverdraftFacilityDetailsDto::getNetDisbursementAmount)
					.orElse(null);
			invoice.setDisbursedAmount(transferred != null ? transferred
					: invoice.getBankAvailableBalance() != null
							? invoice.getBankAvailableBalance() : invoice.resolveDisbursementAmount());
			invoice.setDisbursementReference(response.getUpstreamReference());
			invoice.setResponseCode(response.getResponseCode());
			invoice.setResponseDescription("Funds disbursed to settlement account");
			repository.saveAndFlush(invoice);

			log.info("Invoice {} disbursed — amount: {} reference: {}", invoice.getReference(),
					invoice.getDisbursedAmount(), invoice.getDisbursementReference());

			recordDisbursementOutcome(invoice, true, null);
			recordTimelineEvent(invoice, ReviewEventType.DISBURSED, String.format("%s to %s (%s)",
					WebUtil.formatAmount(invoice.getDisbursedAmount(), String.valueOf(invoice.getCurrency())),
					maskAccountNumber(invoice.getSettlementAccount(), '*'), invoice.getDisbursementReference()));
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
		invoice.setDisbursementOutcomeUnknown(true);
		repository.saveAndFlush(invoice);

		log.error("Invoice {} parked after disbursement attempt {} with UNKNOWN outcome: {}",
				invoice.getReference(), invoice.getDisbursementAttempts(), reason);

		recordDisbursementOutcome(invoice, false, invoice.getResponseDescription());
		recordTimelineEvent(invoice, ReviewEventType.DISBURSEMENT_FAILED, invoice.getResponseDescription());
		notifyDisbursementFailure(invoice);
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

		// Every attempt, not just the last: "the bank tried three times" is the story the timeline
		// exists to tell, and it cannot be reconstructed from a single terminal row.
		recordTimelineEvent(invoice, ReviewEventType.DISBURSEMENT_FAILED,
				String.format("Attempt %d of %d: %s", invoice.getDisbursementAttempts(),
						serviceConfig.getInvoiceDisbursementMaxAttempts(), reason));

		// Only the terminal outcome is mailed. A retryable attempt is noise: the job will try again
		// on its own, and an inbox that fills with "attempt 2 of 5 failed" is an inbox nobody reads
		// on the day the one that matters arrives.
		if (InvoiceStatus.ERROR == invoice.getStatus()) {
			notifyDisbursementFailure(invoice);
		}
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

	/**
	 * Tells the credit team an invoice has stopped moving. Sent to the SAME static recipient list the
	 * review queue uses — a config list, not a lookup of who is logged in: this runs on the scheduled
	 * job thread where there is no user, and the people who recover a failed disbursement are a
	 * standing team, not whoever happened to touch the invoice.
	 * <p>
	 * Notification must never take the money path down with it — a mail server that is refusing
	 * connections cannot be allowed to abort the disbursement cycle for every other invoice behind
	 * this one, so the failure is logged and swallowed.
	 */
	private void notifyDisbursementFailure(Invoice invoice) {

		var recipients = systemSettingService.getRecipients(RecipientList.INVOICE_REVIEW_NOTIFICATION).to();

		if (recipients.isEmpty()) {
			log.warn("No invoice notification recipients configured — nobody was told invoice {} needs attention",
					invoice.getReference());
			return;
		}

		try {
			var subject = String.format("Invoice Disbursement Needs Attention - %s", invoice.getReference());
			notificationService.sendEmail(recipients.toArray(String[]::new), subject,
					getDisbursementFailureEmailBody(invoice), true);
		} catch (Exception exception) {
			log.error("Failed to send disbursement failure notification for invoice: {}",
					invoice.getReference(), exception);
		}
	}

	private void sendBoReviewNotification(Invoice invoice) {

		var recipientLists = systemSettingService.getRecipients(RecipientList.INVOICE_REVIEW_NOTIFICATION);
		var recipients = recipientLists.to();
		var ccRecipients = recipientLists.cc();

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

	/** The debtor's users who may confirm: "an invoice from {supplier} awaits your confirmation". */
	private void notifyDebtorConfirmers(Invoice invoice) {

		var confirmers = debtorConfirmers(invoice.getDebtorParticipantId());

		if (confirmers.isEmpty()) {
			// Nobody at the debtor can act — say so loudly; the invoice will otherwise sit in the leg
			// until somebody notices. The pack tells credit to check the anchor's mandates at setup.
			log.warn("Debtor {} has no user who may confirm (APPROVE_TRANSACTION or CONFIRM_INVOICE) — invoice {} cannot be confirmed",
					invoice.getDebtorName(), invoice.getReference());
			return;
		}

		var recipients = confirmers.stream().map(User::getEmail).toArray(String[]::new);
		var subject = String.format("Invoice Awaiting Your Confirmation | %s [%s]",
				invoice.getSupplierName(), invoice.getReference());
		notificationService.sendEmail(recipients, subject, getDebtorConfirmationRequiredEmailBody(invoice), true);
	}

	/**
	 * The supplier withdrew an invoice the debtor's confirmers had been asked to confirm. Failures are
	 * swallowed like the disbursement notices: the withdrawal has happened, and a mail failure must not
	 * report it to the supplier as refused.
	 */
	private void notifyDebtorOfWithdrawal(Invoice invoice) {

		try {
			var confirmers = debtorConfirmers(invoice.getDebtorParticipantId());
			if (confirmers.isEmpty()) {
				return;
			}
			var subject = String.format("Invoice Withdrawn by %s | %s", invoice.getSupplierName(),
					invoice.getReference());
			notificationService.sendEmail(confirmers.stream().map(User::getEmail).toArray(String[]::new), subject,
					getDebtorWithdrawalEmailBody(invoice), true);
		} catch (Exception exception) {
			log.error("Failed to tell the debtor invoice {} was withdrawn", invoice.getReference(), exception);
		}
	}

	/** The supplier's initiator: the debtor confirmed, or declined with the reason. */
	private void notifyInitiatorOfDebtorDecision(Invoice invoice, boolean confirmed) {

		var initiatorOptional = userService.get(invoice.getInitiatedBy());
		if (initiatorOptional.isEmpty()) {
			return;
		}

		var subject = confirmed
				? String.format("Your Invoice Has Been Confirmed by %s | %s", invoice.getDebtorName(),
						invoice.getReference())
				: String.format("Your Invoice Has Been Declined by %s | %s", invoice.getDebtorName(),
						invoice.getReference());
		notificationService.sendEmail(new String[]{initiatorOptional.get().getEmail()}, subject,
				getDebtorDecisionEmailBody(invoice, confirmed), true);
	}

	/**
	 * The debtor's approval rules refused to queue the confirmation. Both parties who can do something
	 * about it are told: credit (who sizes the anchor's tiers and re-drives from the back office) and the
	 * supplier's initiator (whose invoice is stalled, not lost).
	 */
	private void notifyOfDebtorConfirmationRefusal(Invoice invoice, String reason) {

		var subject = String.format("Invoice Discounting Debtor Confirmation Refused - %s", invoice.getReference());
		var content = getDebtorConfirmationRefusedEmailBody(invoice, reason);

		var recipientLists = systemSettingService.getRecipients(RecipientList.INVOICE_REVIEW_NOTIFICATION);
		var recipients = new ArrayList<>(recipientLists.to());
		recipients.addAll(recipientLists.cc());
		userService.get(invoice.getInitiatedBy()).map(User::getEmail).ifPresent(recipients::add);

		if (recipients.isEmpty()) {
			log.warn("No recipients for debtor confirmation refusal of invoice: {}", invoice.getReference());
			return;
		}
		notificationService.sendEmail(recipients.toArray(String[]::new), subject, content, true);
	}

	// --- Email templates ---

	/**
	 * Who at the debtor may confirm — its transaction approvers OR a CONFIRM_INVOICE holder, the same
	 * rule the approval engine applies ({@code AuthorizationServiceImpl.isClientApprover}). One user
	 * holding both is listed once.
	 */
	private List<User> debtorConfirmers(String debtorParticipantId) {

		var byId = new LinkedHashMap<String, User>();
		for (var permission : List.of(SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION,
				SystemPermission.ROLE_CLIENT_CONFIRM_INVOICE)) {
			for (var user : userService.getClientUsersByPermission(debtorParticipantId, permission)) {
				byId.putIfAbsent(user.getId(), user);
			}
		}
		return new ArrayList<>(byId.values());
	}

	private String getDebtorConfirmationRequiredEmailBody(Invoice invoice) {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;padding-top:20px;" +
				"font-family:Verdana'>Good day,<br/><br/>" +
				String.format("%s has submitted an invoice against your organisation for discounting, and it " +
						"needs your confirmation before the bank reviews it. See details below:",
						escapeEmailHtml(invoice.getSupplierName())) +
				String.format("<h4>Reference: %s</h4>", invoice.getReference()) +
				String.format("<h4>Invoice Number: %s</h4>", escapeEmailHtml(invoice.getInvoiceNumber())) +
				String.format("<h4>Amount: %s</h4>", WebUtil.formatAmount(invoice.getAmount(),
						String.valueOf(invoice.getCurrency()))) +
				String.format("<h4>Due Date: %s</h4>", WebUtil.formatEmailDate(invoice.getDueDate())) +
				"<br/><p>Log in to Online Banking and open Invoices to Confirm to review the invoice and its " +
				"supporting documents, then confirm or decline it.</p>" +
				"<p>For your security, do not share your login credentials or any verification codes with " +
				"anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	private String getDebtorWithdrawalEmailBody(Invoice invoice) {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;padding-top:20px;" +
				"font-family:Verdana'>Good day,<br/><br/>" +
				String.format("%s has withdrawn the invoice below, which was awaiting your confirmation. Nothing " +
						"further is needed from you; it no longer appears under Supplier Invoices.",
						escapeEmailHtml(invoice.getSupplierName())) +
				String.format("<h4>Reference: %s</h4>", invoice.getReference()) +
				String.format("<h4>Invoice Number: %s</h4>", escapeEmailHtml(invoice.getInvoiceNumber())) +
				String.format("<h4>Amount: %s</h4>", WebUtil.formatAmount(invoice.getAmount(),
						String.valueOf(invoice.getCurrency()))) +
				"<br/><p>For your security, do not share your login credentials or any verification codes with " +
				"anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	private String getDebtorDecisionEmailBody(Invoice invoice, boolean confirmed) {

		var outcome = confirmed
				? String.format("%s has confirmed your invoice, and it is now with the bank for review.",
						escapeEmailHtml(invoice.getDebtorName()))
				: String.format("%s has declined your invoice. See details below:",
						escapeEmailHtml(invoice.getDebtorName()));

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;padding-top:20px;" +
				"font-family:Verdana'>Good day,<br/><br/>" + outcome +
				String.format("<h4>Reference: %s</h4>", invoice.getReference()) +
				String.format("<h4>Invoice Number: %s</h4>", escapeEmailHtml(invoice.getInvoiceNumber())) +
				String.format("<h4>Amount: %s</h4>", WebUtil.formatAmount(invoice.getAmount(),
						String.valueOf(invoice.getCurrency()))) +
				String.format("<h4>Debtor: %s</h4>", escapeEmailHtml(invoice.getDebtorName())) +
				(confirmed ? "" : String.format("<h4>Reason: %s</h4>",
						escapeEmailHtml(invoice.getRejectedReason()))) +
				"<br/><p>For your security, do not share your login credentials or any verification codes with " +
				"anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	private String getDebtorConfirmationRefusedEmailBody(Invoice invoice, String reason) {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;padding-top:20px;" +
				"font-family:Verdana'>Good day,<br/><br/>" +
				String.format("The invoice below was approved by %s but could not be sent to %s for " +
						"confirmation, because the debtor's approval rules could not accept it. The bank's credit " +
						"team will correct the debtor's approval set-up and resend it; nothing is needed from the " +
						"supplier.", escapeEmailHtml(invoice.getSupplierName()),
						escapeEmailHtml(invoice.getDebtorName())) +
				String.format("<h4>Reference: %s</h4>", invoice.getReference()) +
				String.format("<h4>Invoice Number: %s</h4>", escapeEmailHtml(invoice.getInvoiceNumber())) +
				String.format("<h4>Amount: %s</h4>", WebUtil.formatAmount(invoice.getAmount(),
						String.valueOf(invoice.getCurrency()))) +
				String.format("<h4>Reason: %s</h4>", escapeEmailHtml(reason)) +
				"<br/><p>Credit team: open the invoice under Invoice Discounting in the back office and use " +
				"Resend to Debtor once the debtor's approval tiers cover this amount.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}


	/**
	 * Records the supplier's rates, and the indicative figures they produce, onto the invoice.
	 *
	 * <p>The browser already computed these for display ({@code invoice-form.js}), but that lives only
	 * in the page and dies with it — every one of these columns existed from the first build and was
	 * never written by anything, so the customer's own invoice page has never shown a price. Recomputing
	 * here makes the SERVER the authority: the quote shown and the quote recorded cannot disagree, and a
	 * later change to the supplier's rates cannot restate what an in-flight invoice appeared to cost.
	 * Keep the arithmetic in step with {@code calculateIndicativePricing} in that file.
	 *
	 * <p>⚠️ These figures are INDICATIVE. Disbursement pays the GROSS approved amount
	 * ({@code resolveDisbursementAmount}); the discount and fee are charged on the facility side. So
	 * nothing here is ever subtracted from a payout, and no surface may label the net figure as what
	 * the supplier will receive.
	 *
	 * <p>No-ops when the supplier has no rates. The mandatory-rate guard in
	 * {@code ParticipantServiceImpl.updateInvoiceDiscountingConfig} refuses to enable a supplier without
	 * them, so this is belt and braces — and recording no quote is better than recording an invented one.
	 */
	private void snapshotPricing(Invoice invoice, InvoiceDiscountingFacility facility) {

		var discountRate = facility.getDiscountRate();
		var feeRate = facility.getFeeRate();

		if (discountRate == null || feeRate == null) {
			log.warn("Supplier [{}] has no discounting rates configured — invoice [{}] records no pricing",
					facility.getParticipantId(), invoice.getReference());
			return;
		}

		// Same day count the form shows: whole days from today to the due date. Validation above has
		// already refused a due date that is not at least minTenorDays away, so this cannot be negative
		// in practice; floored at zero anyway so a pricing helper can never produce a negative charge.
		var tenorDays = Math.max(0L, ChronoUnit.DAYS.between(LocalDate.now(), invoice.getDueDate()));
		var amount = invoice.getAmount();

		var discountAmount = amount.multiply(discountRate)
				.divide(PERCENT_DIVISOR, PRICING_MATH)
				.multiply(BigDecimal.valueOf(tenorDays))
				.divide(DAYS_IN_YEAR, PRICING_MATH)
				.setScale(2, RoundingMode.HALF_UP);

		var feeAmount = amount.multiply(feeRate)
				.divide(PERCENT_DIVISOR, PRICING_MATH)
				.setScale(2, RoundingMode.HALF_UP);

		invoice.setDiscountRate(discountRate);
		invoice.setFeeRate(feeRate);
		invoice.setTenorDays((int) tenorDays);
		invoice.setDiscountAmount(discountAmount);
		invoice.setFeeAmount(feeAmount);
		invoice.setNetAmount(amount.subtract(discountAmount).subtract(feeAmount));
	}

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
				String.format("<h4>Due Date: %s</h4>", WebUtil.formatEmailDate(invoice.getDueDate())) +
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
				String.format("<h4>Due Date: %s</h4>", WebUtil.formatEmailDate(invoice.getDueDate())) +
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
				"Your invoice discounting request has been approved by the bank. See details below:" +
				String.format("<h4>Reference: %s</h4>", invoice.getReference()) +
				String.format("<h4>Invoice Number: %s</h4>", escapeEmailHtml(invoice.getInvoiceNumber())) +
				// One amount: the bank approves an invoice as raised. The review no longer sets a separate
				// approved figure, so a second "Approved Amount" row only ever printed blank.
				String.format("<h4>Amount: %s</h4>", WebUtil.formatAmount(invoice.getAmount(),
						String.valueOf(invoice.getCurrency()))) +
				String.format("<h4>Debtor: %s</h4>", escapeEmailHtml(invoice.getDebtorName())) +
				"<br/><p>The bank pays out on business days between 08:00 and 17:00: it deducts its charge and " +
				"transfers the net amount to your settlement account. You will receive a further email once the " +
				"funds have been transferred.</p>" +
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
				disbursementFiguresHtml(invoice) +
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

	/**
	 * The payout as the bank made it: the same three figures, in the same order, as the invoice page's
	 * Payout block (sanctioned, charge deducted, transferred). The sanctioned and charge rows are the bank's
	 * own figures and are left out when it did not return them, rather than shown as an estimate.
	 */
	private String disbursementFiguresHtml(Invoice invoice) {

		var currency = String.valueOf(invoice.getCurrency());
		var charge = invoice.resolveBankCharge();
		return (invoice.getBankApprovedLimit() != null
						? String.format("<h4>Sanctioned: %s</h4>", WebUtil.formatAmount(invoice.getBankApprovedLimit(), currency))
						: "") +
				(charge != null
						? String.format("<h4>Charge Deducted: %s</h4>", WebUtil.formatAmount(charge, currency))
						: "") +
				String.format("<h4>Transferred to Settlement Account: %s</h4>",
						WebUtil.formatAmount(invoice.getDisbursedAmount(), currency));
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

	private String getDisbursementFailureEmailBody(Invoice invoice) {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;padding-top:20px;" +
				"font-family:Verdana'>Good day,<br/><br/>" +
				"Disbursement of the following invoice did not complete and needs attention:" +
				String.format("<h4>Reference: %s</h4>", invoice.getReference()) +
				String.format("<h4>Invoice Number: %s</h4>", escapeEmailHtml(invoice.getInvoiceNumber())) +
				String.format("<h4>Supplier: %s</h4>", escapeEmailHtml(invoice.getSupplierName())) +
				String.format("<h4>Amount: %s</h4>", WebUtil.formatAmount(invoice.resolveDisbursementAmount(),
						String.valueOf(invoice.getCurrency()))) +
				String.format("<h4>Attempts: %s</h4>", invoice.getDisbursementAttempts()) +
				// The failure text carries a BankersRealm response through to a human mailbox —
				// escape it like any other value this service did not author.
				String.format("<h4>Reason: %s</h4>",
						StringUtils.hasText(invoice.getResponseDescription())
								? escapeEmailHtml(invoice.getResponseDescription()) : "No reason recorded") +
				// No clickable link, like every other back-office notice: staff are trained never to follow
				// a link in an email that asks them to sign in. The reference above finds the invoice.
				"<p>Please login to the back office portal and open the invoice under Invoice Discounting " +
				"to review and retry it.</p>" +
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
