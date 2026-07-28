package zw.co.innbucks.online.banking.service.impl;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.dto.IndividualOnboardingDto;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.model.Credential;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.service.IndividualOnboardingService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.HashMap;
import java.util.Set;

@Slf4j
@Service
// rollbackOn = Exception: core's ValidationException is CHECKED, and jakarta's default rolls back only on
// RuntimeException/Error. Without this a rejected username would COMMIT the participant it had already
// flushed — leaving a user-less individual nobody can log into and that post() refuses to repair.
@Transactional(rollbackOn = Exception.class)
@RequiredArgsConstructor
public class IndividualOnboardingServiceImpl implements IndividualOnboardingService {

	private static final String AUDIT_RESOURCE_TYPE = "Participant";

	private final ParticipantService  participantService;
	private final UserService         userService;
	private final AuditEventPublisher auditEventPublisher;

	@Override
	@SneakyThrows
	public Participant onboardIndividual(IndividualOnboardingDto request) {

		try {
			return createIndividual(request);
		} catch (Exception e) {
			// Before the rethrow, not after: the rollback is already coming, and a FAILURE is written
			// immediately (a SUCCESS would wait for a commit that never arrives). A refused onboarding —
			// a duplicate username, an email already in use — is exactly what someone asks the trail
			// about later.
			var details = new HashMap<String, Object>();
			details.put("username", request.getUsername());
			details.put("email", request.getEmail());
			details.put("clientName", String.format("%s %s",
					request.getFirstName().trim(), request.getLastName().trim()));
			auditEventPublisher.publishFailure(AuditAction.CLIENT_ONBOARDED, e.getMessage(), details);
			throw e;
		}
	}

	private Participant createIndividual(IndividualOnboardingDto request) {

		var participant = participantService.createIndividual(Participant.builder()
				.name(String.format("%s %s", request.getFirstName().trim(), request.getLastName().trim()))
				.email(request.getEmail())
				.participantType(ParticipantType.INDIVIDUAL)
				// SIMPLE is the only auth type that makes sense for a one-person profile: the initiator
				// is their own approver. The confirmation-code toggle, not the auth type, is what makes
				// this feel like "no authorization" when it is switched off.
				.authType(AuthType.SIMPLE)
				.twoFactorAuthEnabled(request.getTransactionConfirmationEnabled())
				.active(true)
				.build());

		// Through UserService.post, never around it: it assigns the fixed individual permission set and
		// sends the one set-password email. One transaction, so a rejected username (or any other user
		// validation failure) rolls the profile back rather than stranding a user-less individual.
		userService.post(User.builder()
				.firstName(request.getFirstName().trim())
				.lastName(request.getLastName().trim())
				.email(request.getEmail())
				.msisdn(request.getMsisdn())
				.participantId(participant.getId())
				.active(true)
				.userPermissions(Set.of())
				.credential(Credential.builder()
						.username(request.getUsername())
						.active(true)
						.build())
				.build());

		log.info("User [{}] onboarded individual client [{}] with id [{}]",
				WebUtil.getUserFullName(), participant.getName(), participant.getId());

		// The profile itself. Its login is recorded separately by UserService.post as USER_CREATED — this
		// one answers "who admitted this client to the bank", which no other record does.
		var event = AuditEvent.builder()
				.action(AuditAction.CLIENT_ONBOARDED)
				.result(AuditResult.SUCCESS)
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(participant.getId())
				.build();
		event.with("clientName", participant.getName());
		event.with("clientType", ParticipantType.INDIVIDUAL.name());
		event.with("email", participant.getEmail());
		event.with("username", request.getUsername());
		event.with("authType", AuthType.SIMPLE.name());
		event.with("transactionConfirmationEnabled", participant.isTwoFactorAuthEnabled());
		auditEventPublisher.publish(event);

		return participant;
	}
}
