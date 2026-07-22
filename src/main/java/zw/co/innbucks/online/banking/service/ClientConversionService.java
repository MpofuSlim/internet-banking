package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.online.banking.domain.model.Participant;

/**
 * Converts an existing corporate profile into an individual (retail) profile.
 *
 * <p>Lives in its own service rather than on {@link ParticipantService}: the conversion realigns the
 * client's single user, so it needs {@code UserService} — and UserService already depends on
 * ParticipantService, so hosting it there would create a constructor cycle. Same reason
 * {@code onboardIndividual} sits on its own {@link IndividualOnboardingService}.
 */
public interface ClientConversionService {

	/**
	 * Converts the corporate at {@code clientId} to an individual: flips the type, drops auth to SIMPLE
	 * (the individual is their own approver), and realigns the surviving login to the fixed individual
	 * mandate. Refuses — without changing anything — if the profile is not a corporate, does not have
	 * exactly one active user, or still has money in flight.
	 */
	Participant convertToIndividual(String clientId);
}
