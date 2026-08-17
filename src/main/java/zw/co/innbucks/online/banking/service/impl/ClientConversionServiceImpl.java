package zw.co.innbucks.online.banking.service.impl;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.enums.StandingOrderStatus;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.repository.BatchRepository;
import zw.co.innbucks.online.banking.repository.ParticipantRepository;
import zw.co.innbucks.online.banking.repository.StandingOrderRepository;
import zw.co.innbucks.online.banking.repository.TransactionRepository;
import zw.co.innbucks.online.banking.repository.UserRepository;
import zw.co.innbucks.online.banking.service.ClientConversionService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.HashMap;
import java.util.List;

@Slf4j
@Service
// rollbackOn = Exception: core's ValidationException is CHECKED and jakarta rolls back only on
// RuntimeException/Error by default. Without this a refused conversion could leave the type flipped but
// the user's mandate un-realigned — a corporate-shaped user on an individual profile.
@Transactional(rollbackOn = Exception.class)
@RequiredArgsConstructor
public class ClientConversionServiceImpl implements ClientConversionService {

	private static final String AUDIT_RESOURCE_TYPE = "Participant";

	// Terminal transaction states. The in-flight check EXCLUDES these rather than listing intermediates,
	// so a future intermediate status counts as in-flight by default (protects the terminal set, per the
	// query-safety principle). Batches carry the same TranStatus.
	private static final List<TranStatus> TERMINAL_STATUSES = List.of(
			TranStatus.COMPLETED, TranStatus.REJECTED, TranStatus.CANCELLED,
			TranStatus.EXPIRED, TranStatus.ERROR, TranStatus.ABORTED);

	// Standing orders carry their OWN status enum, invisible to the TranStatus check above. An order raised
	// under corporate approval would keep firing against a profile that has since dropped to SIMPLE.
	private static final List<StandingOrderStatus> TERMINAL_ORDER_STATUSES = List.of(
			StandingOrderStatus.COMPLETED, StandingOrderStatus.CANCELLED,
			StandingOrderStatus.REJECTED, StandingOrderStatus.ERROR);

	private final ParticipantService    participantService;
	private final ParticipantRepository participantRepository;
	private final UserService           userService;
	private final UserRepository        userRepository;
	private final TransactionRepository   transactionRepository;
	private final BatchRepository         batchRepository;
	private final StandingOrderRepository standingOrderRepository;
	private final AuditEventPublisher     auditEventPublisher;

	@Override
	@SneakyThrows
	public Participant convertToIndividual(String clientId) {

		// get(), NOT findByIdAndValidate(): that refuses an INACTIVE participant. A corporate is often
		// deactivated while it is being wound down to a one-person profile, and validating here refused the
		// conversion with "not active, please contact support" — leaving the only route to it blocked by
		// the very step an operator would naturally take first.
		var participant = participantService.get(clientId)
				.orElseThrow(() -> new ValidationException(String.format("Unknown participant id %s", clientId)));
		try {
			return convert(participant);
		} catch (Exception e) {
			// FAILURE before the rethrow, not after: the rollback is already coming and a SUCCESS would
			// wait for a commit that never arrives. A refused conversion — money still in flight, more
			// than one login — is exactly what someone asks the trail about later.
			var details = new HashMap<String, Object>();
			details.put("clientName", participant.getName());
			details.put("participantType", participant.getParticipantType().name());
			auditEventPublisher.publishFailure(AuditAction.CORPORATE_CONVERTED_TO_INDIVIDUAL, e.getMessage(), details);
			throw e;
		}
	}

	@SneakyThrows
	private Participant convert(Participant participant) {

		if (ParticipantType.CORPORATE != participant.getParticipantType()) {
			throw new ValidationException("Only corporate profiles can be converted to an individual");
		}

		// One login. Refuse rather than silently deactivating extras — the operator decides who stays, in
		// the open. findAllByParticipantId is the client's OWN users (native, no profile-access union),
		// which is what "how many logins does this profile have" means.
		var users = userRepository.findAllByParticipantId(participant.getId());
		if (users.size() != 1 || !users.get(0).isActive()) {
			throw new ValidationException(String.format(
					"An individual profile is one login. This corporate has %d user(s) — leave a single "
							+ "active user, then convert.", users.size()));
		}

		// No money mid-flight. Dropping to SIMPLE removes the second-approver path an INITIATED or
		// PENDING_AUTHORIZATION transfer is waiting on, which would strand it with no way to complete.
		if (transactionRepository.existsByClientIdAndStatusNotIn(participant.getId(), TERMINAL_STATUSES)
				|| batchRepository.existsByClientIdAndStatusNotIn(participant.getId(), TERMINAL_STATUSES)) {
			throw new ValidationException("This corporate still has transactions in progress. Let them "
					+ "complete or cancel them before converting.");
		}
		// A standing order outlives the conversion and keeps emitting transactions under the new SIMPLE
		// mandate — approved by rules the client no longer has. Stop them first, in the open.
		if (standingOrderRepository.existsByClientIdAndStatusNotIn(participant.getId(), TERMINAL_ORDER_STATUSES)) {
			throw new ValidationException("This corporate still has standing orders. Cancel them before "
					+ "converting, or they will keep running against the converted profile.");
		}

		var previousAuthType = participant.getAuthType();

		participant.setParticipantType(ParticipantType.INDIVIDUAL);
		participant.setAuthType(AuthType.SIMPLE);
		participantRepository.saveAndFlush(participant);

		// Realign the surviving login to the fixed individual mandate — strips any corporate permission
		// so the person cannot reach a corporate capability the feature matrix might later re-enable.
		userService.applyIndividualPermissionSet(users.get(0));

		var event = AuditEvent.builder()
				.action(AuditAction.CORPORATE_CONVERTED_TO_INDIVIDUAL)
				.result(AuditResult.SUCCESS)
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(participant.getId())
				.build();
		event.with("clientName", participant.getName());
		event.with("previousAuthType", previousAuthType != null ? previousAuthType.name() : null);
		event.with("authType", AuthType.SIMPLE.name());
		auditEventPublisher.publish(event);

		log.info("User [{}] converted corporate [{}] id [{}] to an individual profile",
				WebUtil.getUserFullName(), participant.getName(), participant.getId());

		return participant;
	}
}
