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
import zw.co.innbucks.core.util.Util;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.audit.AuditJson;
import zw.co.innbucks.online.banking.domain.dto.AccountInquiryResponseDto;
import zw.co.innbucks.online.banking.domain.dto.ZimraCapturedAccountDto;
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
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.service.UtilityService;
import zw.co.innbucks.online.banking.service.ZimraRegistrationService;
import zw.co.innbucks.online.banking.util.AccountNumbers;
import zw.co.innbucks.online.banking.util.ResponseCodes;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The ZIMRA registration, for a corporate and for the bank itself. Modelled on the beneficiary flow for the capture (SIMPLE branch →
 * {@code initiateActionApproval}) and on the client dual-control service for the confirmation: the remote
 * SIGN_UP runs OUTSIDE any transaction of ours, and the local records move only on ZIMRA's {@code 000}.
 *
 * <p>Two channels, one flow. A corporate picks from accounts back office linked for it. The bank's finance
 * staff register the back-office participant itself, and that participant has no linked accounts to pick
 * from: they enter account numbers, the server inquires each one, and the rows are created only when ZIMRA
 * accepts the set. The channel is the SESSION participant's type and nothing a request can say; everything
 * else (one in flight, supersede, the initiator's own confirmation, the outcome handling) is shared.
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
	static final String NOT_SENT_MESSAGE        =
			"The registration could not be checked and was not sent to ZIMRA. Please capture it again.";
	static final String NO_CHANGES_MESSAGE      =
			"No changes to save: the TIN and the nominated accounts are unchanged";
	static final String SUPERSEDED_MESSAGE      = "Superseded by a later capture";

	/** The aggregator's "service error / no definitive answer" — never a decline. */
	private static final String UPSTREAM_UNKNOWN_CODE = "096";
	private static final String BILL_DETAILS          = "BILL_DETAILS";
	private static final String NONE                  = "none";
	private static final String CHANNEL_CLIENT        = "CLIENT";
	private static final String CHANNEL_BACK_OFFICE   = "BACK_OFFICE";
	private static final String WALLET                = "WALLET";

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
	private final TransactionService                 transactionService;
	private final SystemSettingService               systemSettingService;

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
	                                    TransactionTemplate transactionTemplate,
	                                    TransactionService transactionService,
	                                    SystemSettingService systemSettingService) {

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
		this.transactionService = transactionService;
		this.systemSettingService = systemSettingService;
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
		var bankChannel = isBankChannel(participant);
		refuseCrossedChannel(participant, capture, bankChannel);

		var registered = clientAccountRepository.findAllByParticipantIdAndZimraTaxAccountTrue(participantId);
		var currentTin = trimOrNull(participant.getTin());
		var tinChanged = !tin.equals(currentTin);

		// The client picks linked rows by id; the bank enters numbers the server then inquires.
		List<ClientAccount> selected = List.of();
		List<ZimraCapturedAccountDto> captured = List.of();
		boolean sameSet;
		if (bankChannel) {
			captured = resolveBankSelection(participant, capture);
			sameSet = branchByNumber(captured).equals(branchByNumber(registered));
		} else {
			selected = resolveSelection(participantId, capture.getAccountIds(), participant, capture);
			sameSet = idsOf(registered).equals(idsOf(selected));
		}

		if (!tinChanged && sameSet) {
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
				// Bank channel: only the entered accounts that are ALREADY rows have an id yet; the rest
				// get theirs when ZIMRA accepts the set, and the list is rewritten then.
				.accountIds(bankChannel ? alreadyLinkedIds(participantId, captured)
						: selected.stream().map(ClientAccount::getId).toList())
				.previousAccountIds(registered.stream().map(ClientAccount::getId).toList())
				.accountsSummary(bankChannel ? summariseCaptured(captured) : summarise(selected))
				.previousAccountsSummary(bankChannel ? summariseWithHolder(registered) : summarise(registered))
				.capturedAccounts(bankChannel ? AuditJson.toJson(captured) : null)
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
	 *
	 * <p>The bank registering itself answers to ONE gate, the bank-tax capture permission: the feature
	 * matrix is for client-facing capabilities and says yes to the back-office participant by design, so
	 * this check is the whole control here and must not rely on the URL rule in front of it.
	 */
	private Optional<String> eligibilityRefusal(Participant participant) {

		if (isBankChannel(participant)) {
			return WebUtil.hasPermission(String.valueOf(SystemPermission.ZIMRA_TAX_PAY_INITIATE))
					|| WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_ADMIN))
					? Optional.empty()
					: Optional.of("You do not have permission to register the bank's ZIMRA tax accounts");
		}
		if (!clientFeatureService.isEnabled(ClientFeature.ZIMRA_DOMESTIC_TAX, participant)) {
			return Optional.of("ZIMRA domestic tax is not available on your profile");
		}
		if (ParticipantType.CORPORATE != participant.getParticipantType()) {
			return Optional.of("ZIMRA tax registration is available to corporate clients and the bank only");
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

	// ---------------------------------------------------------------------------------------------
	// the bank's own registration (back-office participant)
	// ---------------------------------------------------------------------------------------------

	private static boolean isBankChannel(Participant participant) {

		return ParticipantType.BACK_OFFICE == participant.getParticipantType();
	}

	/**
	 * Each channel has its own way of naming accounts and may not borrow the other's: ids would let the
	 * back office nominate a row nobody inquired, and numbers would let a client nominate an account
	 * back office never linked for it.
	 */
	@SneakyThrows
	private void refuseCrossedChannel(Participant participant, ZimraRegistrationCaptureDto capture, boolean bankChannel) {

		var carriesIds = capture.getAccountIds() != null && !capture.getAccountIds().isEmpty();
		var carriesNumbers = capture.getAccounts() != null && !capture.getAccounts().isEmpty();
		if (bankChannel ? carriesIds : carriesNumbers) {
			var reason = bankChannel
					? "Enter the bank's account numbers; accounts cannot be selected by id here"
					: "Select from your linked accounts; account numbers cannot be entered here";
			auditDenied(reason, captureDetails(participant, capture));
			throw new ValidationException(reason);
		}
	}

	/**
	 * The entered numbers, each described by the SERVER's inquiry. Nothing the browser said about an
	 * account survives except its number and the branch chosen for it; an account the inquiry does not
	 * vouch for is refused, not skipped.
	 */
	@SneakyThrows
	private List<ZimraCapturedAccountDto> resolveBankSelection(Participant participant,
	                                                           ZimraRegistrationCaptureDto capture) {

		Map<String, String> branchByNumber = new LinkedHashMap<>();
		if (capture.getAccounts() != null) {
			for (var entered : capture.getAccounts()) {
				var number = entered == null ? null : AccountNumbers.normalize(trimOrNull(entered.getAccountNumber()));
				if (StringUtils.hasText(number)) {
					// The same number twice is one account; the first branch entered for it stands.
					branchByNumber.putIfAbsent(number, trimOrNull(entered.getBranchCode()));
				}
			}
		}
		if (branchByNumber.isEmpty()) {
			var reason = "At least one account must be entered";
			auditDenied(reason, captureDetails(participant, capture));
			throw new ValidationException(reason);
		}

		List<ZimraCapturedAccountDto> captured = new ArrayList<>();
		for (var entry : branchByNumber.entrySet()) {
			try {
				captured.add(inquireBankAccount(participant.getId(), entry.getKey(), entry.getValue()));
			} catch (ValidationException e) {
				var details = captureDetails(participant, capture);
				details.put("accountNumber", entry.getKey());
				auditDenied(e.getMessage(), details);
				throw e;
			}
		}
		return captured;
	}

	/**
	 * One account, as core banking describes it right now, or the reason it cannot pay the bank's tax.
	 * Run at capture AND again at confirmation, so a capture confirmed later is judged on the account as
	 * it then is. (The inquiry is cached for a few minutes; this is not a guard against a change inside
	 * that window.)
	 */
	private ZimraCapturedAccountDto inquireBankAccount(String participantId, String number, String branchCode)
			throws ValidationException {

		var label = "Account " + mask(number);

		var defect = AccountNumbers.defect(number, AccountNumbers.Source.FORM);
		if (defect.isPresent()) {
			throw new ValidationException("Account " + defect.get());
		}
		if (zw.co.innbucks.core.util.TransactionUtil.isWalletAccount(number)) {
			throw new ValidationException(label + " is a wallet; only bank accounts can pay ZIMRA tax");
		}

		AccountInquiryResponseDto inquiry = transactionService.getAccountDetails(number, Optional.empty());
		if (inquiry == null || !ResponseCodes.TRAN_SUCCESS.equals(inquiry.getResponseCode())) {
			throw new ValidationException(label + " could not be found");
		}
		if (WALLET.equalsIgnoreCase(inquiry.getType())) {
			throw new ValidationException(label + " is a wallet; only bank accounts can pay ZIMRA tax");
		}
		if (inquiry.getCurrency() == null) {
			throw new ValidationException(label + " has no currency on record and cannot be registered");
		}

		var linked = clientAccountService.getClientAccountByNumber(participantId, number);
		if (linked.isPresent() && linked.get().isReadOnlyAccount()) {
			throw new ValidationException(label + " is linked as read-only and cannot be used for payments");
		}

		// A customer account posts in its own branch, so a branch sent for one is dropped rather than
		// refused. Only an account the inquiry gives no branch for (a general ledger) takes the choice.
		String branch;
		String branchName;
		if (StringUtils.hasText(inquiry.getBranchId())) {
			branch = inquiry.getBranchId();
			branchName = inquiry.getBranchName();
		} else {
			systemSettingService.validateAccountBranch(branchCode);
			branch = branchCode;
			branchName = branchCode == null ? inquiry.getBranchName() : systemSettingService.getAccountBranches().stream()
					.filter(option -> branchCode.equals(option.getCode()))
					.map(option -> option.getName())
					.findFirst().orElse(branchCode);
		}

		return ZimraCapturedAccountDto.builder()
				.accountNumber(number)
				.branchCode(branch)
				.holderName(holderName(inquiry))
				.currency(inquiry.getCurrency().name())
				.accountType(inquiry.getType())
				.branchName(branchName)
				.build();
	}

	/**
	 * The house mask, for values that have not been validated yet: what a person typed may be blank or
	 * two characters long, and describing a refusal must never be the thing that throws.
	 */
	private static String mask(String number) {

		if (!StringUtils.hasText(number)) {
			return "";
		}
		try {
			return Util.maskAccountNumber(number.trim(), '*');
		} catch (RuntimeException e) {
			return "****";
		}
	}

	/** First and last name as the transfer page joins them; a general ledger carries its name in the first. */
	private static String holderName(AccountInquiryResponseDto inquiry) {

		return (Optional.ofNullable(inquiry.getFirstName()).orElse("") + " "
				+ Optional.ofNullable(inquiry.getLastName()).orElse("")).trim();
	}

	private List<String> alreadyLinkedIds(String participantId, List<ZimraCapturedAccountDto> captured) {

		return captured.stream()
				.map(account -> clientAccountService.getClientAccountByNumber(participantId, account.getAccountNumber()))
				.flatMap(Optional::stream)
				.map(ClientAccount::getId)
				.toList();
	}

	private static Set<String> idsOf(List<ClientAccount> accounts) {

		return accounts.stream().map(ClientAccount::getId).collect(Collectors.toSet());
	}

	/** Number → branch, blank and null alike: what "the same set" means when the set is entered by number. */
	private static Map<String, String> branchByNumber(List<?> accounts) {

		Map<String, String> byNumber = new java.util.HashMap<>();
		for (var account : accounts) {
			if (account instanceof ClientAccount row) {
				byNumber.put(row.getAccountNumber(), Optional.ofNullable(trimOrNull(row.getBranchId())).orElse(""));
			} else if (account instanceof ZimraCapturedAccountDto entered) {
				byNumber.put(entered.getAccountNumber(), Optional.ofNullable(trimOrNull(entered.getBranchCode())).orElse(""));
			}
		}
		return byNumber;
	}

	/** Null on a client capture; a row that claims to be the bank's but cannot be read is a refusal. */
	@SneakyThrows
	private static List<ZimraCapturedAccountDto> capturedAccounts(ZimraRegistrationRequest request) {

		if (!StringUtils.hasText(request.getCapturedAccounts())) {
			return List.of();
		}
		var captured = Util.fromJsonList(request.getCapturedAccounts(), ZimraCapturedAccountDto.class);
		if (captured == null || captured.isEmpty()) {
			throw new ValidationException("The captured accounts could not be read. Capture the registration again");
		}
		return captured;
	}

	/** "1234****5678 - USD - Holder Name (Branch)": the bank's trail names whose account it is. */
	private static String summariseCaptured(List<ZimraCapturedAccountDto> accounts) {

		return accounts.stream()
				.map(account -> describe(mask(account.getAccountNumber()),
						account.getCurrency(), account.getHolderName(), account.getBranchName()))
				.collect(Collectors.joining(", "));
	}

	private static String summariseWithHolder(List<ClientAccount> accounts) {

		return accounts.stream()
				.map(account -> describe(
						StringUtils.hasText(account.getMask()) ? account.getMask() : account.getAccountNumber(),
						account.getCurrency() == null ? null : account.getCurrency().name(),
						account.getName(), account.getBranchName()))
				.collect(Collectors.joining(", "));
	}

	private static String describe(String mask, String currency, String holder, String branch) {

		var described = String.join(" - ", java.util.stream.Stream.of(mask, currency, holder)
				.filter(StringUtils::hasText).toList());
		return StringUtils.hasText(branch) ? described + " (" + branch + ")" : described;
	}

	/**
	 * ZIMRA accepted the set, so the bank's accounts become linked rows now and not a moment earlier: a
	 * missing row is created from the inquiry's description, an existing one is reused (a de-nominated
	 * account keeps its row, so re-nominating it is this branch), and a reused row takes the branch
	 * chosen this time. Runs inside the completing transaction; returns the ids the flags are set from.
	 */
	private Set<String> linkCapturedAccounts(ZimraRegistrationRequest request, Participant participant,
	                                         List<ZimraCapturedAccountDto> captured, List<String> created) {

		Set<String> ids = new LinkedHashSet<>();
		for (var account : captured) {
			var existing = clientAccountService.getClientAccountByNumber(participant.getId(), account.getAccountNumber());
			ClientAccount row;
			if (existing.isPresent()) {
				row = existing.get();
				if (!Objects.equals(trimOrNull(row.getBranchId()), trimOrNull(account.getBranchCode()))) {
					row.setBranchId(account.getBranchCode());
					row.setBranchName(account.getBranchName());
					// A plain save, not put(): put() overlays only NON-null fields, so it could never clear
					// a branch back to "head office".
					row = clientAccountRepository.saveAndFlush(row);
				}
			} else {
				row = clientAccountService.post(ClientAccount.builder()
						.participantId(participant.getId())
						.accountNumber(account.getAccountNumber())
						.mask(mask(account.getAccountNumber()))
						.name(account.getHolderName())
						.currency(zw.co.innbucks.core.dto.enums.Currency.valueOf(account.getCurrency()))
						.accountType(account.getAccountType())
						.branchId(account.getBranchCode())
						.branchName(account.getBranchName())
						.readOnlyAccount(false)
						.build());
				created.add(row.getMask());
			}
			ids.add(row.getId());
		}
		request.setAccountIds(new ArrayList<>(ids));
		return ids;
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
			// Until the SIGN_UP has actually been sent, nothing that goes wrong can have changed anything
			// at ZIMRA: such a failure is definitive, and must not tell the user the change may have landed.
			var signUpSent = false;

			// The confirmation is already committed and audited by the delegator; whatever ZIMRA answers
			// next, the DECISION stands. Nothing here may rethrow — an escaping exception would leave the
			// row INITIATED behind a terminal action, and no later confirmation could ever reach it.
			try {
				var participant = participantService.get(request.getParticipantId())
						.orElseThrow(() -> new ValidationException("Invalid participant"));

				// The accounts may have moved since capture (unlinked, made read-only, closed at the bank);
				// a stale capture must not be sent as if it still held. Everything that can REFUSE runs
				// here, before ZIMRA is told anything.
				List<ClientAccount> selected = List.of();
				List<ZimraCapturedAccountDto> captured = List.of();
				List<Map<String, String>> toRegister;
				if (isBankChannel(participant)) {
					List<ZimraCapturedAccountDto> current = new ArrayList<>();
					for (var account : capturedAccounts(request)) {
						current.add(inquireBankAccount(participant.getId(), account.getAccountNumber(),
								account.getBranchCode()));
					}
					if (current.isEmpty()) {
						throw new ValidationException("No account was captured. Capture the registration again");
					}
					captured = current;
					toRegister = captured.stream()
							.map(account -> Map.of("accountNumber", account.getAccountNumber(),
									"currency", account.getCurrency()))
							.toList();
				} else {
					var eligible = clientAccountService.getZimraEligibleAccounts(request.getParticipantId()).stream()
							.collect(Collectors.toMap(ClientAccount::getId, Function.identity()));
					selected = request.getAccountIds().stream().map(eligible::get).toList();
					if (selected.isEmpty() || selected.stream().anyMatch(java.util.Objects::isNull)) {
						throw new ValidationException("An account nominated at capture is no longer eligible for "
								+ "ZIMRA tax payments. Capture the registration again");
					}
					toRegister = providerAccounts(selected);
				}

				signUpSent = true;
				var response = utilityService.registerTaxpayerAccounts(request.getTin(), toRegister);
				var code = response == null ? null : response.getResponseCode();

				if (ResponseCodes.TRAN_SUCCESS.equals(code)) {
					try {
						complete(request, participant, selected, captured, response);
					} catch (Throwable e) {
						// ZIMRA has ALREADY accepted the set. Whatever stopped our own records following
						// it, this is never a decline: recording it as one would tell finance the old
						// registration still holds while ZIMRA enforces the new one.
						log.error("ZIMRA accepted registration {} but the local records could not be updated",
								request.getId(), e);
						fail(request, null, OUTCOME_UNKNOWN_MESSAGE, true);
					}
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
				// A refusal we made ourselves is definitive, and so is anything that failed before the
				// SIGN_UP left (an account inquiry that threw: ZIMRA was never asked). Only a failure once
				// the SIGN_UP is on its way leaves the outcome open.
				if (!signUpSent) {
					fail(request, null, validation.orElse(NOT_SENT_MESSAGE), false);
				} else {
					fail(request, null, validation.orElse(OUTCOME_UNKNOWN_MESSAGE), validation.isEmpty());
				}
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
	                      List<ZimraCapturedAccountDto> captured, TransactionDto response) {

		var billDetails = response.getAdditionalData() == null ? null : response.getAdditionalData().get(BILL_DETAILS);
		var taxpayerName = billDetails != null && StringUtils.hasText(String.valueOf(billDetails))
				? String.valueOf(billDetails) : request.getTaxpayerName();
		var bankChannel = isBankChannel(participant);
		List<String> created = new ArrayList<>();

		transactionTemplate.executeWithoutResult(status -> {
			// The bank's accounts are linked HERE, in the same transaction as the flags and the TIN, so
			// there is never a linked-but-unregistered row or a registration pointing at no row.
			var selectedIds = bankChannel
					? linkCapturedAccounts(request, participant, captured, created)
					: idsOf(selected);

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

		var details = requestDetails(request);
		if (bankChannel) {
			details.put("accountsCreated", created.isEmpty() ? NONE : String.join(", ", created));
		}
		auditEventPublisher.publishSuccess(AuditAction.ZIMRA_REGISTRATION_COMPLETED, AUDIT_RESOURCE_TYPE,
				request.getId(), details);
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
		// Only a back-office capture carries the inquired accounts, so their presence IS the channel.
		details.put("channel", request.getCapturedAccounts() != null ? CHANNEL_BACK_OFFICE : CHANNEL_CLIENT);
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
		details.put("channel", isBankChannel(participant) ? CHANNEL_BACK_OFFICE : CHANNEL_CLIENT);
		details.put("tinBefore", Optional.ofNullable(trimOrNull(participant.getTin())).orElse(NONE));
		details.put("tinAfter", capture == null ? null : trimOrNull(capture.getTin()));
		details.put("accountIds", capture == null ? null : capture.getAccountIds());
		if (capture != null && capture.getAccounts() != null) {
			// Masked here rather than left to the sanitizer: it masks by key, and a list is one value.
			details.put("accountsEntered", capture.getAccounts().stream()
					.filter(Objects::nonNull)
					.map(account -> mask(account.getAccountNumber()))
					.collect(Collectors.joining(", ")));
		}
		return details;
	}

	@Override
	public JpaCrudRepository<ZimraRegistrationRequest> getRepository() {

		return repository;
	}
}
