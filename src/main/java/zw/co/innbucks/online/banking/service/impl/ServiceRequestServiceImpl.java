package zw.co.innbucks.online.banking.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.exception.ResourceNotFoundException;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.core.util.TransactionUtil;
import zw.co.innbucks.core.util.Util;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.RecipientList;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.enums.RequestType;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.ServiceRequest;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.repository.ServiceRequestRepository;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.FileExportService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.ServiceRequestService;
import zw.co.innbucks.online.banking.util.ResponseCodes;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static zw.co.innbucks.online.banking.util.ServiceUtils.getServiceRequestApprovedEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getServiceRequestApprovalRequiredEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getServiceRequestRejectedEmailNotification;

@Slf4j
@Service
@RequiredArgsConstructor
public class ServiceRequestServiceImpl extends AbstractJpaCrudService<ServiceRequest> implements ServiceRequestService {

	protected final ServiceRequestRepository repository;
	protected final ServiceConfig            serviceConfig;
	protected final UserService              userService;
	protected final ActionService            actionService;
	protected final ClientAccountService     accountService;
	protected final ParticipantService       participantService;
	protected final ClientFeatureService     clientFeatureService;
	protected final NotificationService      notificationService;
	protected final AuthorizationService     authorizationService;
	protected final FileExportService        fileExportService;
	protected final ApprovalDelegator        approvalDelegator;
	protected final AuditEventPublisher      auditEventPublisher;
	protected final SystemSettingService     systemSettingService;

	/** Every audit record about a service request names it the same way. */
	protected static final String AUDIT_RESOURCE_TYPE = "ServiceRequest";

	@Override
	public JpaCrudRepository<ServiceRequest> getRepository() {

		return repository;
	}

	@Override
	public ActionResponseDto initiate(ServiceRequest serviceRequest) {

		//validate client
		var participantOptional = participantService.get(serviceRequest.getClientId());

		if (participantOptional.isEmpty()) {
			log.warn("Failed to locate linked client with clientId: {}, requestedBy: {}",
					serviceRequest.getClientId(), WebUtil.getUserFullName());
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Failed to locate linked client")
					.build();
		}

		var participant = participantOptional.get();

		// Server-side half of the client feature matrix — hiding the nav is not security, since every
		// client user holds the same ROLE_CLIENT authorities whatever their type.
		if (!clientFeatureService.isEnabled(ClientFeature.SERVICE_REQUESTS, participant)) {
			log.warn("Service request blocked — not enabled for clientId: {}, requestedBy: {}",
					serviceRequest.getClientId(), WebUtil.getUserFullName());
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Service requests are not available on this profile")
					.build();
		}

		//validate client accounts for clients
		var accountOptional = accountService.getClientAccount(WebUtil.getParticipantId(),
				serviceRequest.getSourceAccount());

		if (accountOptional.isEmpty()) {
			log.warn("Failed to locate linked account with clientId: {} accountId: {}, requestedBy: {}",
					WebUtil.getParticipantName(), serviceRequest.getSourceAccount(), WebUtil.getUserFullName());
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Failed to locate linked account")
					.build();
		}

		var sourceAccount = accountOptional.get();

		// Read-only custodial accounts always qualify; full-access USD (FCA) accounts join them only
		// while ClientFeature.USD_CASH_REQUESTS is on for the client — the same rule that builds the
		// account picker, so a listed account is never refused here.
		if (RequestType.CASH_INSTRUCTION == serviceRequest.getType()
				&& !accountService.isCashRequestEligible(sourceAccount)) {
			log.warn("Attempt to initiate service request with ineligible account blocked for clientId: {} " +
							"accountNumber: {}, requestedBy: {}"
					, WebUtil.getParticipantName(), sourceAccount.getAccountNumber(), WebUtil.getUserFullName());

			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Cash instructions are not available for the selected account")
					.build();
		}

		//validate fee account
		var feeAccountOptional = accountService.getClientAccount(WebUtil.getParticipantId(),
				serviceRequest.getFeeAccount());

		if (feeAccountOptional.isEmpty()) {
			log.warn("Failed to locate linked fee account with clientId: {} accountId: {}, requestedBy: {}",
					WebUtil.getParticipantName(), serviceRequest.getFeeAccount(), WebUtil.getUserFullName());
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Failed to locate linked fee account")
					.build();
		}

		var feeAccount = feeAccountOptional.get();

		//validate amount
		if (serviceRequest.getAmount() == null || serviceRequest.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Amount must be greater than 0")
					.build();
		}

		//set request details
		serviceRequest.setReference(TransactionUtil.getStan());
		serviceRequest.setSourceAccount(sourceAccount.getAccountNumber());
		serviceRequest.setFeeAccount(feeAccount.getAccountNumber());
		serviceRequest.setCurrency(sourceAccount.getCurrency());
		serviceRequest.setStatus(TranStatus.INITIATED);
		serviceRequest.setInitiatedBy(WebUtil.getUserId());
		serviceRequest.setInitiatorName(WebUtil.getUserFullName());
		serviceRequest.setClientId(participant.getId());

		//save the request
		serviceRequest = this.post(serviceRequest);

		//create queued action for approval workflow
		var queuedAction = QueuedAction.builder()
				.resourceId(serviceRequest.getId())
				.status(ActionStatus.PENDING)
				.createdBy(WebUtil.getUserId())
				.action(Action.SERVICE_REQUEST)
				.clientId(serviceRequest.getClientId())
				.build();

		var actionResponse = authorizationService.initiateAction(
				queuedAction, serviceRequest.getAmount(), serviceRequest.getCurrency());

		if (!"00".equalsIgnoreCase(actionResponse.getResponseCode())) {
			serviceRequest.setStatus(TranStatus.ERROR);
			serviceRequest.setResponseCode(actionResponse.getResponseCode());
			serviceRequest.setResponseDescription(actionResponse.getResponseDescription());
			put(serviceRequest);
			return actionResponse;
		}

		auditEventPublisher.publishSuccess(AuditAction.SERVICE_REQUEST_INITIATED, AUDIT_RESOURCE_TYPE,
				serviceRequest.getId(), serviceRequestDetails(serviceRequest));

		//notify approvers
		var approvers = userService.getClientUsersByPermission(participant.getId(),
				SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);

		if (!approvers.isEmpty()) {
			var approverEmails = approvers.stream().map(User::getEmail).toArray(String[]::new);
			var notificationContent = getServiceRequestApprovalRequiredEmailNotification(serviceRequest,
					participant.getName());
			var subject = String.format("Service Request Approval Needed | %s [%s]",
					WebUtil.getParticipantName(), serviceRequest.getReference());
			notificationService.sendEmail(approverEmails, subject, notificationContent, true);
		}

		//set response details on the request
		serviceRequest.setResponseCode(ResponseCodes.TRAN_PENDING_AUTHORIZATION);
		serviceRequest.setResponseDescription("Request initiated and is now pending authorization");
		put(serviceRequest);

		return ActionResponseDto.builder()
				.responseCode(ResponseCodes.SUCCESS)
				.responseDescription("Service request has been submitted and is pending approval")
				.resourceId(serviceRequest.getId())
				.build();
	}

	@Override
	@SneakyThrows
	public ActionResponseDto initiateApproval(String requestId) {

		var requestOptional = repository.findFirstByIdAndClientId(requestId, WebUtil.getParticipantId());

		if (requestOptional.isEmpty()) {
			log.warn("Failed to locate service request with id: {} for clientId: {}, requestedBy: {}",
					requestId, WebUtil.getParticipantId(), WebUtil.getUserFullName());
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Failed to locate linked service request")
					.build();
		}

		var serviceRequest = requestOptional.get();

		//validate request status
		if (TranStatus.INITIATED != serviceRequest.getStatus()
				&& TranStatus.PARTIALLY_APPROVED != serviceRequest.getStatus()) {
			throw new ValidationException("The service request is no longer eligible for approval");
		}

		var queuedActionOptional = actionService.getActionByResource(serviceRequest.getId(),
				WebUtil.getParticipantId());

		if (queuedActionOptional.isEmpty()) {
			log.warn("Failed to locate linked action for requestId: {} linked to clientId: {}, requestedBy: {}",
					serviceRequest.getId(), WebUtil.getParticipantId(), WebUtil.getUserFullName());
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Failed to locate linked approval action")
					.build();
		}

		return authorizationService.initiateActionApproval(queuedActionOptional.get());
	}

	@Override
	@SneakyThrows
	public ServiceRequest cancelRequest(String requestId) {

		var serviceRequest = getAndValidateServiceRequest(WebUtil.getParticipantId(), requestId);

		//check if status is valid to be canceled
		if (TranStatus.INITIATED != serviceRequest.getStatus()
				&& TranStatus.PARTIALLY_APPROVED != serviceRequest.getStatus()) {
			throw new ValidationException("The service request is no longer eligible for cancellation");
		}

		serviceRequest.setStatus(TranStatus.CANCELLED);
		serviceRequest.setResponseCode(ResponseCodes.REJECTED);
		serviceRequest.setResponseDescription("Request cancelled by initiator");

		//invalidate queued action to prevent stale approvals
		actionService.getActionByResource(requestId, WebUtil.getParticipantId())
				.ifPresent(action -> {
					action.setStatus(ActionStatus.CANCELLED);
					actionService.put(action);
				});

		auditEventPublisher.publishSuccess(AuditAction.SERVICE_REQUEST_CANCELLED, AUDIT_RESOURCE_TYPE,
				serviceRequest.getId(), serviceRequestDetails(serviceRequest));

		return put(serviceRequest);
	}

	/** What the request was for, in the terms a reader would recognise it by. */
	protected Map<String, Object> serviceRequestDetails(ServiceRequest serviceRequest) {

		var details = new HashMap<String, Object>();
		details.put("reference", serviceRequest.getReference());
		details.put("type", serviceRequest.getType());
		details.put("amount", serviceRequest.getAmount());
		details.put("currency", serviceRequest.getCurrency());
		details.put("sourceAccount", serviceRequest.getSourceAccount());
		details.put("narration", serviceRequest.getNarration());
		details.put("batchId", serviceRequest.getBatchId());
		return details;
	}

	@Override
	public ServiceRequest processApproval(ActionApprovalRequest request) {
		return approvalDelegator.process(request, new ApprovalFlowHooks());
	}

	/** Variance points for {@link ApprovalDelegator} — the flow order lives there. */
	private final class ApprovalFlowHooks implements ApprovalDelegator.Hooks<ServiceRequest, ServiceRequest> {

		@Override
		public Optional<QueuedAction> resolveAction(ActionApprovalRequest request) {
			return approvalDelegator.resolveParticipantScopedAction(request);
		}

		// A batch-ENTRY rejection carries both the parent batch id (resourceId) and the child instruction
		// id (resourceEntryId); the queued action resolves to the parent batch's SERVICE_REQUEST_BATCH
		// action, but the resource we act on is the single child instruction.
		private boolean isBatchEntry(ActionApprovalRequest request) {
			return StringUtils.hasText(request.getResourceId())
					&& StringUtils.hasText(request.getResourceEntryId());
		}

		@Override
		public Optional<ServiceRequest> loadResource(QueuedAction action, ActionApprovalRequest request) {
			var batchEntry = isBatchEntry(request);
			action.setResourceEntry(batchEntry);
			return batchEntry
					? repository.findFirstByIdAndBatchIdAndClientId(request.getResourceEntryId(),
							action.getResourceId(), action.getClientId())
					: get(action.getResourceId());
		}

		@Override
		public boolean isEligible(ServiceRequest serviceRequest) {
			return serviceRequest.getStatus() == TranStatus.INITIATED
					|| serviceRequest.getStatus() == TranStatus.PARTIALLY_APPROVED;
		}

		@Override
		public ServiceRequest actionNotFound(ActionApprovalRequest request) {
			log.warn("Failed to locate linked action for resourceId: {} linked to clientId: {}, requestedBy: {}",
					request.getResourceId(), WebUtil.getParticipantId(), WebUtil.getUserFullName());
			return ServiceRequest.builder()
					.responseCode(ResponseCodes.NOT_FOUND)
					.responseDescription("Failed to locate linked request")
					.build();
		}

		@Override
		public ServiceRequest resourceNotFound(QueuedAction action) {
			log.warn("Failed to locate service request with id: {} for clientId: {}, requestedBy: {}",
					action.getResourceId(), WebUtil.getParticipantId(), WebUtil.getUserFullName());
			return ServiceRequest.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Failed to locate linked service request")
					.build();
		}

		@Override
		public ServiceRequest notEligible(ServiceRequest serviceRequest) {
			log.warn("Attempted approval on service request {} in non-approvable status {}",
					serviceRequest.getId(), serviceRequest.getStatus());
			return ServiceRequest.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Service request is no longer eligible for approval")
					.build();
		}

		@Override
		public ServiceRequest approved(ServiceRequest serviceRequest, ActionApprovalRequest request,
		                               ActionResponseDto authResponse) {
			serviceRequest.setApprovedBy(WebUtil.prependCurrentUser(serviceRequest.getApprovedBy()));
			put(serviceRequest);
			return processApprovedRequest(serviceRequest);
		}

		@Override
		public ServiceRequest partiallyApproved(ServiceRequest serviceRequest, ActionResponseDto authResponse) {
			serviceRequest.setApprovedBy(WebUtil.prependCurrentUser(serviceRequest.getApprovedBy()));
			serviceRequest.setStatus(TranStatus.PARTIALLY_APPROVED);
			serviceRequest.setResponseCode(ResponseCodes.PARTIALLY_APPROVED);
			serviceRequest.setResponseDescription("Request partially approved and pending final authorization");
			put(serviceRequest);
			return serviceRequest;
		}

		@Override
		public ServiceRequest rejected(ServiceRequest serviceRequest, ActionApprovalRequest request,
		                               ActionResponseDto authResponse) {
			serviceRequest.setRejectedBy(WebUtil.prependCurrentUser(serviceRequest.getRejectedBy()));
			serviceRequest.setStatus(TranStatus.REJECTED);
			serviceRequest.setRejectedReason(request.getMessage());
			serviceRequest.setResponseCode(authResponse.getResponseCode());
			serviceRequest.setResponseDescription(authResponse.getResponseDescription());
			put(serviceRequest);

			var initiatorOptional = userService.get(serviceRequest.getInitiatedBy());

			// Batch-entry rejections stay quiet — the batch-level outcome notifies the initiator once,
			// so we don't spam them with a separate email per rejected instruction.
			if (initiatorOptional.isPresent() && initiatorOptional.get().getEmail() != null
					&& !isBatchEntry(request)) {
				var notificationContent = getServiceRequestRejectedEmailNotification(serviceRequest);
				var subject = String.format("Your Service Request Has Been Rejected on Online Banking | %s [%s]",
						WebUtil.getParticipantName(), serviceRequest.getReference());
				notificationService.sendEmail(new String[]{initiatorOptional.get().getEmail()}, subject,
						notificationContent, true);
			}

			//existing contract: rejection echoes the auth response on a synthetic entity
			return unhandled(authResponse);
		}

		@Override
		public ServiceRequest unhandled(ActionResponseDto authResponse) {
			return ServiceRequest.builder()
					.responseCode(authResponse.getResponseCode())
					.responseDescription(authResponse.getResponseDescription())
					.build();
		}
	}

	@Override
	public Page<ServiceRequest> getClientServiceRequests(String clientId, Pageable pageable) {

		// batchId IS NULL — exclude instructions that belong to a Batch Cash Requests upload
		return repository.findAllByClientIdAndBatchIdIsNull(clientId, pageable);
	}

	@Override
	public Page<ServiceRequest> searchClientServiceRequests(String clientId, String search, Pageable pageable) {

		search = search.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
		return repository.searchByClientIdAndBatchIdIsNull(clientId, search, pageable);
	}

	@SneakyThrows
	private ServiceRequest getAndValidateServiceRequest(String clientId, String requestId) {

		var requestOptional = repository.findFirstByIdAndClientId(requestId, clientId);

		if (requestOptional.isEmpty()) {
			log.warn("Failed to locate service request with id: {} for clientId: {}, requestedBy: {}",
					requestId, clientId, WebUtil.getUserFullName());
			throw new ResourceNotFoundException("Failed to locate linked service request");
		}

		return requestOptional.get();
	}

	private ServiceRequest processApprovedRequest(ServiceRequest serviceRequest) {

		serviceRequest.setStatus(TranStatus.COMPLETED);
		serviceRequest.setResponseCode(ResponseCodes.SUCCESS);
		serviceRequest.setResponseDescription("Request has been approved and submitted for processing");
		put(serviceRequest);

		//send email notifications
		sendApprovalNotifications(serviceRequest);

		return serviceRequest;
	}

	private void sendApprovalNotifications(ServiceRequest serviceRequest) {

		var notificationContent = getServiceRequestApprovedEmailNotification(serviceRequest);
		var subject = String.format("Service Request Approved | %s [%s]",
				WebUtil.getParticipantName(), serviceRequest.getReference());

		//generate POP attachment
		var attachmentData = fileExportService.generateServiceRequestConfirmation(
				serviceRequest.getClientId(), serviceRequest.getId());
		var attachmentName = String.format("Service-Request-Confirmation-%s.pdf", LocalDateTime.now());

		//collect all recipients
		var configured = systemSettingService.getRecipients(RecipientList.SERVICE_REQUEST_NOTIFICATION);
		List<String> recipients = new ArrayList<>(configured.to());
		List<String> ccRecipients = new ArrayList<>(configured.cc());

		//add custom notification emails from request
		if (serviceRequest.getNotificationEmails() != null) {
			ccRecipients.addAll(serviceRequest.getNotificationEmails());
		}

		//notify initiator
		var initiatorOptional = userService.get(serviceRequest.getInitiatedBy());
		initiatorOptional.ifPresent(user -> {
			if (user.getEmail() != null) {
				ccRecipients.add(user.getEmail());
			}
		});

		if (!recipients.isEmpty()) {
			notificationService.sendEmail(
					recipients.toArray(String[]::new),
					ccRecipients.toArray(String[]::new),
					new String[]{},
					subject,
					notificationContent,
					attachmentData,
					attachmentName
			);
		} else if (!ccRecipients.isEmpty()) {
			//if no primary recipients configured, send to cc recipients as primary
			notificationService.sendEmail(
					ccRecipients.toArray(String[]::new),
					new String[]{},
					new String[]{},
					subject,
					notificationContent,
					attachmentData,
					attachmentName
			);
		}

		log.info("Sent approval notification for service request: {} to {} recipients",
				serviceRequest.getReference(), recipients.size() + ccRecipients.size());
	}
}
