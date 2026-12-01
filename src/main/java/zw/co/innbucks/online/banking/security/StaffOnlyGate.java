package zw.co.innbucks.online.banking.security;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.online.banking.service.ParticipantService;

/**
 * Keeps customers out of a staff-only deployment: the admin portal, run on the bank's own network, while
 * customers are served by the client portal through its own API (service-config.staff-only).
 *
 * <p>Checked at sign-in AFTER the password (SecurityConfig.daoAuthenticationProvider), so a wrong password is
 * refused and counted exactly as before, and a customer with the right one is refused with the same words
 * (StaffOnlyRefusal) and no session — and no one-time code is ever sent.
 *
 * <p>Fails closed. Staff means: the person's HOME participant is the bank's own (ParticipantType.BACK_OFFICE),
 * read from the database at sign-in. Not a role or a permission, which are data a mistake could hand to a
 * customer; and a participant that cannot be read is not staff.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StaffOnlyGate {

	private final ServiceConfig      serviceConfig;
	private final ParticipantService participantService;

	public void check(UserDetails signingIn) {

		if (!serviceConfig.isStaffOnly() || isStaff(signingIn)) {
			return;
		}
		log.warn("Sign-in refused for {}: this deployment is staff-only", signingIn.getUsername());
		throw new StaffOnlyRefusal();
	}

	boolean isStaff(UserDetails signingIn) {

		if (!(signingIn instanceof AuthenticatedUser user)) {
			return false;
		}
		var home = StringUtils.hasText(user.getHomeParticipantId()) ? user.getHomeParticipantId()
				: user.getParticipantId();
		if (!StringUtils.hasText(home)) {
			return false;
		}
		return participantService.get(home)
				.map(participant -> ParticipantType.BACK_OFFICE == participant.getParticipantType())
				.orElse(false);
	}
}
