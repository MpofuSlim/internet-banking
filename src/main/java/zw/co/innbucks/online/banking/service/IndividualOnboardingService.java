package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.online.banking.domain.dto.IndividualOnboardingDto;
import zw.co.innbucks.online.banking.domain.model.Participant;

public interface IndividualOnboardingService {

	/**
	 * Onboards an individual (retail) client: the profile and its single login user in one
	 * transaction. Deliberately the ONE entry point for creating an individual — the credential
	 * email fires inside it, so a future maker-checker gate can defer the whole thing (profile,
	 * user and credentials) to post-approval by wrapping this single call.
	 *
	 * Lives outside ParticipantService because it needs UserService, which already depends on
	 * ParticipantService — orchestrating from there would close a constructor cycle.
	 */
	Participant onboardIndividual(IndividualOnboardingDto request);
}
