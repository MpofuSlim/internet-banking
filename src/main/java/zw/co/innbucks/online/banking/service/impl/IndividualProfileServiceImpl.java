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
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.enums.StandingOrderStatus;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.repository.BatchRepository;
import zw.co.innbucks.online.banking.repository.ParticipantRepository;
import zw.co.innbucks.online.banking.repository.StandingOrderRepository;
import zw.co.innbucks.online.banking.repository.TransactionRepository;
import zw.co.innbucks.online.banking.repository.UserRepository;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.IndividualProfileService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;

@Slf4j
@Service
// rollbackOn = Exception: core's ValidationException is CHECKED and jakarta rolls back only on
// RuntimeException/Error by default. Without this a refusal after the user was soft-deleted would COMMIT
// a login-less-but-not-deleted profile.
@Transactional(rollbackOn = Exception.class)
@RequiredArgsConstructor
public class IndividualProfileServiceImpl implements IndividualProfileService {

	private static final String AUDIT_RESOURCE_TYPE = "Participant";

	// Terminal transaction states — the in-flight check EXCLUDES these so a new intermediate status counts
	// as in-flight by default. Batches carry the same TranStatus.
	private static final List<TranStatus> TERMINAL_STATUSES = List.of(
			TranStatus.COMPLETED, TranStatus.REJECTED, TranStatus.CANCELLED,
			TranStatus.EXPIRED, TranStatus.ERROR, TranStatus.ABORTED);

	// Standing orders carry their OWN status enum, so the TranStatus check above cannot see them. Without
	// this guard a deleted profile's orders keep firing: the scheduler selects on status + date only, and
	// the template holds its own account number, so nothing downstream notices the profile is gone.
	private static final List<StandingOrderStatus> TERMINAL_ORDER_STATUSES = List.of(
			StandingOrderStatus.COMPLETED, StandingOrderStatus.CANCELLED,
			StandingOrderStatus.REJECTED, StandingOrderStatus.ERROR);

	private final ParticipantService     participantService;
	private final ParticipantRepository  participantRepository;
	private final UserService            userService;
	private final UserRepository         userRepository;
	private final TransactionRepository   transactionRepository;
	private final BatchRepository         batchRepository;
	private final StandingOrderRepository standingOrderRepository;
	private final ClientAccountService   clientAccountService;
	private final AuditEventPublisher    auditEventPublisher;

	@Override
	@SneakyThrows
	public void deleteProfile(String clientId) {

		// get(), NOT findByIdAndValidate(): that refuses an INACTIVE participant, and deactivate-then-delete
		// is the obvious operator sequence — the Options card offers both side by side. Validating here
		// made a deactivated profile impossible to delete, refused with "not active, please contact
		// support". Deleting a deactivated profile is exactly the case we want to allow.
		var participant = participantService.get(clientId)
				.orElseThrow(() -> new ValidationException(String.format("Unknown participant id %s", clientId)));
		try {
			delete(participant);
		} catch (Exception e) {
			// FAILURE before the rethrow — the rollback is coming, and a refused deletion (accounts still
			// linked, money still moving) is exactly what someone asks the trail about later.
			var details = new HashMap<String, Object>();
			details.put("clientName", participant.getName());
			details.put("participantType", participant.getParticipantType().name());
			auditEventPublisher.publishFailure(AuditAction.INDIVIDUAL_PROFILE_DELETED, e.getMessage(), details);
			throw e;
		}
	}

	@SneakyThrows
	private void delete(Participant participant) {

		if (ParticipantType.INDIVIDUAL != participant.getParticipantType()) {
			throw new ValidationException("Only individual profiles can be deleted");
		}

		// Never orphan accounts or money. Unlinking / settling first is a deliberate manual step so the
		// deletion is always of an empty, quiet profile.
		if (clientAccountService.getNumberOfAccounts(participant.getId()) > 0) {
			throw new ValidationException("This profile still has linked accounts. Unlink them before deleting it.");
		}
		if (transactionRepository.existsByClientIdAndStatusNotIn(participant.getId(), TERMINAL_STATUSES)
				|| batchRepository.existsByClientIdAndStatusNotIn(participant.getId(), TERMINAL_STATUSES)) {
			throw new ValidationException("This profile still has transactions in progress. Let them "
					+ "complete or cancel them before deleting it.");
		}
		// Checked separately from the transaction states above: a standing order is a STANDING instruction,
		// so it survives the deletion and keeps debiting unless it is stopped here.
		if (standingOrderRepository.existsByClientIdAndStatusNotIn(participant.getId(), TERMINAL_ORDER_STATUSES)) {
			throw new ValidationException("This profile still has standing orders. Cancel them before "
					+ "deleting it, or they will keep running after the profile is gone.");
		}

		// Soft-delete the single login (deleteUser also frees the username by deleting the credential),
		// then the profile itself. An individual only ever has one user, but iterate defensively.
		userRepository.findAllByParticipantId(participant.getId())
				.forEach(user -> userService.deleteUser(participant.getId(), user.getId()));

		participant.setDeleted(LocalDateTime.now());
		participantRepository.saveAndFlush(participant);

		var event = AuditEvent.builder()
				.action(AuditAction.INDIVIDUAL_PROFILE_DELETED)
				.result(AuditResult.SUCCESS)
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(participant.getId())
				.build();
		event.with("clientName", participant.getName());
		auditEventPublisher.publish(event);

		log.info("User [{}] permanently deleted individual profile [{}] id [{}]",
				WebUtil.getUserFullName(), participant.getName(), participant.getId());
	}
}
