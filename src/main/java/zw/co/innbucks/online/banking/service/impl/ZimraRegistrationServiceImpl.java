package zw.co.innbucks.online.banking.service.impl;

import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.core.dto.auth.ActionTokenRequestDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.ZimraRegistrationCaptureDto;
import zw.co.innbucks.online.banking.domain.dto.ZimraTaxpayerDto;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.enums.ZimraRegistrationStatus;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.ZimraRegistrationRequest;
import zw.co.innbucks.online.banking.repository.ClientAccountRepository;
import zw.co.innbucks.online.banking.repository.ZimraRegistrationRequestRepository;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.UtilityService;
import zw.co.innbucks.online.banking.service.ZimraRegistrationService;
import zw.co.innbucks.online.banking.util.ResponseCodes;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The corporate's own ZIMRA registration. Modelled on the beneficiary flow for the capture (SIMPLE branch →
 * {@code initiateActionApproval}) and on the client dual-control service for the confirmation: the remote
 * SIGN_UP runs OUTSIDE any transaction of ours, and the local records move only on ZIMRA's {@code 000}.
 */
@Slf4j
@Service
@Transactional
public class ZimraRegistrationServiceImpl extends AbstractJpaCrudService<ZimraRegistrationRequest>
		implements ZimraRegistrationService {

	static final String AUDIT_RESOURCE_TYPE = "ZimraRegistration";

	/** Client wording, per the two failure shapes. Flags and TIN are untouched in both cases. */
	static final String OUTCOME_UNKNOWN_MESSAGE =
			"We could not confirm the change with ZIMRA. Please try again shortly.";
	static final String DECLINED_MESSAGE_PREFIX = "ZIMRA declined the registration: ";
	static final String NO_CHANGES_MESSAGE      =
			"No changes to save: the TIN and the nominated accounts are unchanged";
	static final String SUPERSEDED_MESSAGE      = "Superseded by a later capture";

	/** The aggregator's "service error / no definitive answer" — never a decline. */
	private static final String UPSTREAM_UNKNOWN_CODE = "096";
	private static final String BILL_DETAILS          = "BILL_DETAILS";
	private static final String NONE                  = "none";

	private final ZimraRegistrationRequestRepository repository;
	private final ParticipantService                 participantService;
	private final ClientAccountService               clientAccountService;
	private final ClientAccountRepository            clientAccountRepository;
	private final UtilityService                     utilityService;
	private final AuthorizationService               authorizationService;
	private final ActionService                      actionService;
	private final ApprovalDelegator                  approvalDelegator;
	private final ClientFeatureService               clientFeatureService;
	private final AuditEventPublisher                auditEventPublisher;
	private final TransactionTemplate                transactionTemplate;

	public ZimraRegistrationServiceImpl(ZimraRegistrationRequestRepository repository,
	                                    ParticipantService participantService,
	                                    ClientAccountService clientAccountService,
	                                    ClientAccountRepository clientAccountRepository,
	                                    UtilityService utilityService,
	                                    AuthorizationService authorizationService,
	                                    ActionService actionService,
	                                    ApprovalDelegator approvalDelegator,
	                                    ClientFeatureService clientFeatureService,
	                                    AuditEventPublisher auditEventPublisher,
	                                    TransactionTemplate transactionTemplate) {

		this.repository = repository;
		this.participantService = participantService;
		this.clientAccountService = clientAccountService;
		this.clientAccountRepository = clientAccountRepository;
		this.utilityService = utilityService;
		this.authorizationService = authorizationService;
		this.actionService = actionService;
		this.approvalDelegator = approvalDelegator;
		this.clientFeatureService = clientFeatureService;
		this.auditEventPublisher = auditEventPublisher;
		this.transactionTemplate = transactionTemplate;
	}

	@Override
	@SneakyThrows
	public ZimraTaxpayerDto verifyTin(String tin) {

		var participant = currentParticipant();
		var refusal = eligibilityRefusal(participant);
		if (refusal.isPresent()) {
			throw new ValidationException(refusal.get());
		}

		var trimmed = requireTin(tin);
		return toTaxpayer(trimmed, utilityService.verifyTaxpayer(trimmed));
	}

	@Override
	@SneakyThrows
	public ActionResponseDto initiate(ZimraRegistrationCaptureDto capture) {

		// The active profile, never a body value: a participant id in the request would be a way into
		// another company's tax registration.
		var participant = currentParticipant();
		var participantId = participant.getId();

		var refusal = eligibilityRefusal(participant);
		if (refusal.isPresent()) {
			auditDenied(refusal.get(), captureDetails(participant, capture));
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription(refusal.get())
					.build();
		}

		var tin = requireTin(capture.getTin());
		var selected = resolveSelection(participantId, capture.getAccountIds(), participant, capture);

		var registered = clientAccountRepository.findAllByParticipantIdAndZimraTaxAccountTrue(participantId);
		var registeredIds = registered.stream().map(ClientAccount::getId).collect(Collectors.toSet());
		var selectedIds = selected.stream().map(ClientAccount::getId).collect(Collectors.toSet());

		var currentTin = trimOrNull(participant.getTin());
		var tinChanged = !tin.equals(currentTin);

		if (!tinChanged && registeredIds.equals(selectedIds)) {
			auditDenied(NO_CHANGES_MESSAGE, captureDetails(participant, capture));
			throw new ValidationException(NO_CHANGES_MESSAGE);
		}

		// A changed TIN is verified HERE, on the server, at capture — whatever the browser showed. The
		// registered TIN was verified when it was registered and is not asked again.
		var taxpayerName = participant.getTaxpayerName();
		if (tinChanged) {
			var verification = toTaxpayer(tin, utilityService.verifyTaxpayer(tin));
			if (!verification.isVerified()) {
				var reason = "TIN could not be verified with ZIMRA: "
						+ Optional.ofNullable(verification.getResponseDescription()).orElse("no response");
				auditDenied(reason, captureDetails(participant, capture));
				throw new ValidationException(reason);
			}
			taxpayerName = verification.getTaxpayerName();
		}

		// One in flight per participant: an abandoned OTP screen must not block the next try, nor keep
		// counting against the user's pending-action cap.
		repository.findAllByParticipantIdAndStatus(participantId, ZimraRegistrationStatus.INITIATED)
				.forEach(this::supersede);

		var request = post(ZimraRegistrationRequest.builder()
				.participantId(participantId)
				.tin(tin)
				.previousTin(currentTin)
				.taxpayerName(taxpayerName)
				.accountIds(selected.stream().map(ClientAccount::getId).toList())
				.previousAccountIds(registered.stream().map(ClientAccount::getId).toList())
				.accountsSummary(summarise(selected))
				.previousAccountsSummary(summarise(registered))
				.status(ZimraRegistrationStatus.INITIATED)
				.initiatedBy(WebUtil.getUserId())
				.initiatorName(WebUtil.getUserFullName())
				.build());

		var queuedAction = QueuedAction.builder()
				.action(Action.ZIMRA_REGISTRATION)
				.status(ActionStatus.PENDING)
				.resourceId(request.getId())
				.clientId(participantId)
				.createdBy(WebUtil.getUserId())
				.build();

		ActionResponseDto actionResponse;
		try {
			// Amount-less: a nomination is not a payment.
			actionResponse = authorizationService.initiateAction(queuedAction);
		} catch (Exception e) {
			// The pending-action cap THROWS, and a checked exception does not roll this back — so close the
			// row on the way past or it commits as INITIATED with nothing that can ever decide it.
			log.warn("Queueing the ZIMRA registration for participant {} failed: {}", participantId, e.getMessage());
			closeUnqueued(request, e.getMessage(), null);
			throw e;
		}

		if (!ResponseCodes.SUCCESS.equalsIgnoreCase(actionResponse.getResponseCode())) {
			closeUnqueued(request, actionResponse.getResponseDescription(), null);
			return actionResponse;
		}

		// Forced SIMPLE by the engine, so the initiator confirms immediately — the token row is minted here
		// whether or not 2FA is on, and the response tells the browser which of the two it is.
		var approvalResponse = authorizationService.initiateActionApproval(queuedAction);
		if (!ResponseCodes.SUCCESS.equalsIgnoreCase(approvalResponse.getResponseCode())) {
			// The action is already PENDING on the queue by now; leave it there and it counts against
			// the user's pending-action cap for a request nobody can reach.
			closeUnqueued(request, approvalResponse.getResponseDescription(), queuedAction);
			return approvalResponse;
		}

		// Recorded only once the request can actually be confirmed, so a refused token issue reads as one
		// denied capture in the trail rather than "initiated" followed by "denied".
		auditEventPublisher.publishSuccess(AuditAction.ZIMRA_REGISTRATION_INITIATED, AUDIT_RESOURCE_TYPE,
				request.getId(), requestDetails(request));
		return approvalResponse;
	}

	// NOT_SUPPORTED: authorizeAction commits the confirmation in its own short transaction, and the
	// SIGN_UP is a remote call. Held open across it, a failure write after a rolled-back unit of work
	// would go down with it and the row would stay INITIATED behind a terminal action.
	@Override
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public ZimraRegistrationRequest processApproval(ActionApprovalRequest request) {

		return approvalDelegator.process(request, new ApprovalFlowHooks());
	}

	@Override
	@SneakyThrows
	public ZimraRegistrationRequest cancel(String requestId) {

		var participantId = WebUtil.getParticipantId();
		var request = repository.findFirstByIdAndParticipantId(requestId, participantId)
				.orElseThrow(() -> new ValidationException("Registration request not found"));

		if (ZimraRegistrationStatus.INITIATED != request.getStatus()) {
			throw new ValidationException("The registration request is no longer eligible for cancellation");
		}
		requireInitiator(request.getInitiatedBy());

		closeQueuedAction(request.getId(), participantId);

		request.setStatus(ZimraRegistrationStatus.CANCELLED);
		request.setProcessed(LocalDateTime.now());
		request.setResponseCode(ResponseCodes.REJECTED);
		request.setResponseDescription("Cancelled by initiator");
		var cancelled = put(request);

		auditEventPublisher.publishSuccess(AuditAction.ZIMRA_REGISTRATION_CANCELLED, AUDIT_RESOURCE_TYPE,
				request.getId(), requestDetails(request));
		return cancelled;
	}

	@Override
	@SneakyThrows
	public ActionResponseDto resendToken(ActionTokenRequestDto request, boolean useAlternativeDeliveryChannel) {

		// The engine's resend has no action or initiator gate of its own, so it is applied here: this
		// participant's action, of this kind, captured by this user.
		var queuedAction = actionService.getAndValidateAction(request.getActionId(), WebUtil.getParticipantId());
		if (Action.ZIMRA_REGISTRATION != queuedAction.getAction()) {
			throw new ValidationException("Approval action not found");
		}
		requireInitiator(queuedAction.getCreatedBy());

		return authorizationService.resendActionToken(request, useAlternativeDeliveryChannel);
	}

	// ---------------------------------------------------------------------------------------------
	// capture helpers
	// ---------------------------------------------------------------------------------------------

	@SneakyThrows
	private Participant currentParticipant() {

		return participantService.get(WebUtil.getParticipantId())
				.orElseThrow(() -> new ValidationException("Invalid participant"));
	}

	/**
	 * The three gates, in order: the feature matrix (the TYPE-level switch, and the only gate there is once
	 * clients register themselves), corporate only (individuals pay customs, which needs no registration),
	 * and the initiate permission (the same authority a payment needs).
	 */
	private Optional<String> eligibilityRefusal(Participant participant) {

		if (!clientFeatureService.isEnabled(ClientFeature.ZIMRA_DOMESTIC_TAX, participant)) {
			return Optional.of("ZIMRA domestic tax is not available on your profile");
		}
		if (ParticipantType.CORPORATE != participant.getParticipantType()) {
			return Optional.of("ZIMRA tax registration is available to corporate clients only");
		}
		if (!WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT))
				|| !WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION))) {
			return Optional.of("You do not have permission to register ZIMRA tax accounts");
		}
		return Optional.empty();
	}

	@SneakyThrows
	private static String requireTin(String tin) {

		var trimmed = trimOrNull(tin);
		if (trimmed == null) {
			throw new ValidationException("TIN is required");
		}
		return trimmed;
	}

	private static String trimOrNull(String value) {

		return StringUtils.hasText(value) ? value.trim() : null;
	}

	/** Every id must be one of the participant's eligible accounts; anything else is refused, not skipped. */
	@SneakyThrows
	private List<ClientAccount> resolveSelection(String participantId, List<String> accountIds,
	                                             Participant participant, ZimraRegistrationCaptureDto capture) {

		Set<String> ids = accountIds == null ? Set.of() : accountIds.stream()
				.filter(StringUtils::hasText)
				.collect(Collectors.toCollection(HashSet::new));
		if (ids.isEmpty()) {
			var reason = "At least one account must be selected";
			auditDenied(reason, captureDetails(participant, capture));
			throw new ValidationException(reason);
		}

		var eligible = clientAccountService.getZimraEligibleAccounts(participantId).stream()
				.collect(Collectors.toMap(ClientAccount::getId, Function.identity()));

		var selected = ids.stream().map(eligible::get).toList();
		if (selected.stream().anyMatch(java.util.Objects::isNull)) {
			var reason = "One of the selected accounts is not eligible for ZIMRA tax payments";
			auditDenied(reason, captureDetails(participant, capture));
			throw new ValidationException(reason);
		}
		return selected;
	}

	/** A capture still awaiting confirmation when the next one lands: closed, with its action. */
	private void supersede(ZimraRegistrationRequest earlier) {

		closeQueuedAction(earlier.getId(), earlier.getParticipantId());
		earlier.setStatus(ZimraRegistrationStatus.CANCELLED);
		earlier.setProcessed(LocalDateTime.now());
		earlier.setResponseCode(ResponseCodes.REJECTED);
		earlier.setResponseDescription(SUPERSEDED_MESSAGE);
		put(earlier);
		auditEventPublisher.publishSuccess(AuditAction.ZIMRA_REGISTRATION_CANCELLED, AUDIT_RESOURCE_TYPE,
				earlier.getId(), requestDetails(earlier));
	}

	/**
	 * A row whose confirmation can never be reached: the queue refused it, or the token could not be issued.
	 * Closed FAILED so it neither blocks the next capture nor shows as work in progress. When the action
	 * already made it onto the queue it is cancelled too, or it counts against the pending-action cap.
	 */
	private void closeUnqueued(ZimraRegistrationRequest request, String reason, QueuedAction queuedAction) {

		if (queuedAction != null) {
			queuedAction.setStatus(ActionStatus.CANCELLED);
			actionService.put(queuedAction);
		}
		request.setStatus(ZimraRegistrationStatus.FAILED);
		request.setProcessed(LocalDateTime.now());
		request.setResponseCode(ResponseCodes.INVALID_REQUEST);
		request.setResponseDescription(reason);
		put(request);
		auditDenied(reason, requestDetails(request));
	}

	private void closeQueuedAction(String resourceId, String participantId) {

		actionService.getActionByResource(resourceId, participantId)
				.filter(action -> ActionStatus.PENDING == action.getStatus())
				.ifPresent(action -> {
					action.setStatus(ActionStatus.CANCELLED);
					actionService.put(action);
				});
	}

	@SneakyThrows
	private static void requireInitiator(String initiatedBy) {

		if (initiatedBy == null || !initiatedBy.equalsIgnoreCase(WebUtil.getUserId())) {
			throw new ValidationException("Only the user who captured this request can act on it");
		}
	}

	private static ZimraTaxpayerDto toTaxpayer(String tin, TransactionDto response) {

		var verified = response != null && ResponseCodes.TRAN_SUCCESS.equals(response.getResponseCode());
		var name = verified && response.getAdditionalData() != null
				&& response.getAdditionalData().get(BILL_DETAILS) != null
				? String.valueOf(response.getAdditionalData().get(BILL_DETAILS)) : null;

		return ZimraTaxpayerDto.builder()
				.tin(tin)
				.verified(verified)
				.taxpayerName(name)
				.responseCode(response == null ? null : response.getResponseCode())
				.responseDescription(response == null ? null : response.getResponseDescription())
				.reference(response == null ? null : response.getUpstreamReference())
				.build();
	}

	/** "1234****5678 - USD, 2345****6789 - ZWG": recognisable, never the full number. */
	private static String summarise(List<ClientAccount> accounts) {

		return accounts.stream()
				.map(account -> String.format("%s - %s",
						StringUtils.hasText(account.getMask()) ? account.getMask() : account.getAccountNumber(),
						account.getCurrency() == null ? "" : account.getCurrency().name()).trim())
				.collect(Collectors.joining(", "));
	}

	// ---------------------------------------------------------------------------------------------
	// confirmation (the SIGN_UP)
	// ---------------------------------------------------------------------------------------------

	/** Variance points for {@link ApprovalDelegator} — the flow order lives there. */
	private final class ApprovalFlowHooks
			implements ApprovalDelegator.Hooks<ZimraRegistrationRequest, ZimraRegistrationRequest> {

		@Override
		@SneakyThrows
		public Optional<QueuedAction> resolveAction(ActionApprovalRequest request) {

			if (request.getStatus() == ApprovalStatus.REJECTED) {
				return actionService.getActionByResource(request.getResourceId(), WebUtil.getParticipantId());
			}
			// Throws on a miss — participant-scoped, so another company's action id is a miss too.
			return Optional.of(actionService.getAndValidateAction(request.getActionId(), WebUtil.getParticipantId()));
		}

		@Override
		public Optional<ZimraRegistrationRequest> loadResource(QueuedAction action, ActionApprovalRequest request) {

			return repository.findFirstByIdAndParticipantId(action.getResourceId(), WebUtil.getParticipantId());
		}

		@Override
		public boolean isEligible(ZimraRegistrationRequest request) {

			return ZimraRegistrationStatus.INITIATED == request.getStatus();
		}

		@Override
		@SneakyThrows
		public ZimraRegistrationRequest actionNotFound(ActionApprovalRequest request) {

			throw new ValidationException("Approval action not found");
		}

		@Override
		@SneakyThrows
		public ZimraRegistrationRequest resourceNotFound(QueuedAction action) {

			throw new ValidationException("Registration request not found");
		}

		@Override
		@SneakyThrows
		public ZimraRegistrationRequest notEligible(ZimraRegistrationRequest request) {

			throw new ValidationException("The registration request is no longer eligible for confirmation");
		}

		@Override
		public ZimraRegistrationRequest approved(ZimraRegistrationRequest request, ActionApprovalRequest approval,
		                                         ActionResponseDto authResponse) {

			request.setProcessed(LocalDateTime.now());

			// The confirmation is already committed and audited by the delegator; whatever ZIMRA answers
			// next, the DECISION stands. Nothing here may rethrow — an escaping exception would leave the
			// row INITIATED behind a terminal action, and no later confirmation could ever reach it.
			try {
				var participant = participantService.get(request.getParticipantId())
						.orElseThrow(() -> new ValidationException("Invalid participant"));

				// The accounts may have moved since capture (unlinked, made read-only); a stale capture
				// must not be sent as if it still held.
				var eligible = clientAccountService.getZimraEligibleAccounts(request.getParticipantId()).stream()
						.collect(Collectors.toMap(ClientAccount::getId, Function.identity()));
				var selected = request.getAccountIds().stream().map(eligible::get).toList();
				if (selected.isEmpty() || selected.stream().anyMatch(java.util.Objects::isNull)) {
					throw new ValidationException("An account nominated at capture is no longer eligible for "
							+ "ZIMRA tax payments. Capture the registration again");
				}

				var response = utilityService.registerTaxpayerAccounts(request.getTin(), providerAccounts(selected));
				var code = response == null ? null : response.getResponseCode();

				if (ResponseCodes.TRAN_SUCCESS.equals(code)) {
					complete(request, participant, selected, response);
				} else if (code == null || UPSTREAM_UNKNOWN_CODE.equals(code)) {
					fail(request, code, OUTCOME_UNKNOWN_MESSAGE, true);
				} else {
					fail(request, code, DECLINED_MESSAGE_PREFIX
							+ Optional.ofNullable(response.getResponseDescription()).orElse(code), false);
				}
			} catch (Throwable e) {
				var validation = validationMessage(e);
				log.error("Confirmed ZIMRA registration {} could not be applied: {}", request.getId(),
						validation.orElse(e.getMessage()), e);
				// A refusal we made ourselves is definitive; anything else died on the way to ZIMRA, and the
				// change may or may not have landed there.
				fail(request, null, validation.orElse(OUTCOME_UNKNOWN_MESSAGE), validation.isEmpty());
			}
			return request;
		}

		@Override
		public ZimraRegistrationRequest partiallyApproved(ZimraRegistrationRequest request,
		                                                  ActionResponseDto authResponse) {

			// Unreachable while the action is forced SIMPLE; nothing to record locally if it ever is.
			return request;
		}

		@Override
		public ZimraRegistrationRequest rejected(ZimraRegistrationRequest request, ActionApprovalRequest approval,
		                                         ActionResponseDto authResponse) {

			request.setStatus(ZimraRegistrationStatus.CANCELLED);
			request.setProcessed(LocalDateTime.now());
			request.setResponseCode(authResponse.getResponseCode());
			request.setResponseDescription(StringUtils.hasText(approval.getMessage())
					? approval.getMessage() : authResponse.getResponseDescription());
			return put(request);
		}

		@Override
		@SneakyThrows
		public ZimraRegistrationRequest unhandled(ActionResponseDto authResponse) {

			throw new ValidationException(authResponse.getResponseDescription());
		}
	}

	/**
	 * ZIMRA said yes: the participant's TIN and name, every account flag and the request row move together,
	 * in ONE transaction — half a registration (a new TIN with the old accounts) is worse than either whole.
	 */
	private void complete(ZimraRegistrationRequest request, Participant participant, List<ClientAccount> selected,
	                      TransactionDto response) {

		var billDetails = response.getAdditionalData() == null ? null : response.getAdditionalData().get(BILL_DETAILS);
		var taxpayerName = billDetails != null && StringUtils.hasText(String.valueOf(billDetails))
				? String.valueOf(billDetails) : request.getTaxpayerName();
		var selectedIds = selected.stream().map(ClientAccount::getId).collect(Collectors.toSet());

		transactionTemplate.executeWithoutResult(status -> {
			// Re-read every row here rather than writing back the copies loaded before the SIGN_UP round trip:
			// put() overlays every non-null field, so a stale copy would silently undo whatever back office
			// changed on the client or its accounts while ZIMRA was answering. Only the ZIMRA fields move.
			var current = participantService.get(participant.getId()).orElse(participant);
			current.setTin(request.getTin());
			current.setTaxpayerName(taxpayerName);
			participantService.put(current);

			// Replace, never merge: every save sends the whole set, so what is not in it is deregistered.
			for (var existing : clientAccountRepository.findAllByParticipantIdAndZimraTaxAccountTrue(participant.getId())) {
				if (!selectedIds.contains(existing.getId())) {
					existing.setZimraTaxAccount(false);
					clientAccountService.put(existing);
				}
			}
			for (var accountId : selectedIds) {
				var account = clientAccountService.get(accountId).orElse(null);
				if (account != null && !account.isZimraTaxAccount()) {
					account.setZimraTaxAccount(true);
					clientAccountService.put(account);
				}
			}

			request.setStatus(ZimraRegistrationStatus.COMPLETED);
			request.setTaxpayerName(taxpayerName);
			request.setResponseCode(response.getResponseCode());
			request.setResponseDescription(StringUtils.hasText(response.getResponseDescription())
					? response.getResponseDescription() : "Registration saved");
			request.setUpstreamReference(response.getUpstreamReference());
			request.setOutcomeUnknown(false);
			put(request);
		});

		auditEventPublisher.publishSuccess(AuditAction.ZIMRA_REGISTRATION_COMPLETED, AUDIT_RESOURCE_TYPE,
				request.getId(), requestDetails(request));
	}

	private void fail(ZimraRegistrationRequest request, String responseCode, String message, boolean outcomeUnknown) {

		request.setStatus(ZimraRegistrationStatus.FAILED);
		// "006" means ZIMRA (or we) said no. An outcome nobody answered must never carry it: one code meaning
		// both "declined" and "don't know" is how an applied change ends up looking refused.
		request.setResponseCode(responseCode != null ? responseCode
				: outcomeUnknown ? null : ResponseCodes.TRAN_PROCESSING_ERROR);
		request.setResponseDescription(message);
		request.setOutcomeUnknown(outcomeUnknown);
		put(request);

		var details = requestDetails(request);
		details.put("outcomeUnknown", outcomeUnknown);
		auditEventPublisher.publishFailure(AuditAction.ZIMRA_REGISTRATION_FAILED, message, details);
	}

	private static List<Map<String, String>> providerAccounts(List<ClientAccount> accounts) {

		return accounts.stream()
				.map(account -> Map.of(
						"accountNumber", account.getAccountNumber(),
						"currency", account.getCurrency() != null ? account.getCurrency().name() : ""))
				.toList();
	}

	/**
	 * The one sentence written for a person, if there is one. The utility service is reached through a
	 * proxy, so a checked ValidationException can arrive wrapped with a null message — hence the walk.
	 */
	private static Optional<String> validationMessage(Throwable failure) {

		for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
			if (cause instanceof ValidationException && StringUtils.hasText(cause.getMessage())) {
				return Optional.of(cause.getMessage());
			}
			if (cause.getCause() == cause) {
				break;
			}
		}
		return Optional.empty();
	}

	// ---------------------------------------------------------------------------------------------
	// audit
	// ---------------------------------------------------------------------------------------------

	private void auditDenied(String reason, Map<String, Object> details) {

		auditEventPublisher.publishDenied(AuditAction.ZIMRA_REGISTRATION_INITIATED, reason, details);
	}

	/** Before → after, on the record itself: the TIN and the account sets, plus what ZIMRA answered. */
	private static Map<String, Object> requestDetails(ZimraRegistrationRequest request) {

		Map<String, Object> details = new LinkedHashMap<>();
		details.put("requestId", request.getId());
		details.put("participantId", request.getParticipantId());
		details.put("tinBefore", Optional.ofNullable(request.getPreviousTin()).orElse(NONE));
		details.put("tinAfter", request.getTin());
		details.put("taxpayerName", request.getTaxpayerName());
		details.put("accountsBefore", Optional.ofNullable(request.getPreviousAccountsSummary())
				.filter(StringUtils::hasText).orElse(NONE));
		details.put("accountsAfter", request.getAccountsSummary());
		details.put("status", request.getStatus());
		details.put("responseCode", request.getResponseCode());
		details.put("upstreamReference", request.getUpstreamReference());
		return details;
	}

	/** A capture refused before it became a row: what was asked for, against what is registered. */
	private static Map<String, Object> captureDetails(Participant participant, ZimraRegistrationCaptureDto capture) {

		Map<String, Object> details = new LinkedHashMap<>();
		details.put("participantId", participant.getId());
		details.put("tinBefore", Optional.ofNullable(trimOrNull(participant.getTin())).orElse(NONE));
		details.put("tinAfter", capture == null ? null : trimOrNull(capture.getTin()));
		details.put("accountIds", capture == null ? null : capture.getAccountIds());
		return details;
	}

	@Override
	public JpaCrudRepository<ZimraRegistrationRequest> getRepository() {

		return repository;
	}
}
