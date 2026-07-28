package zw.co.innbucks.online.banking.service;

/**
 * Back-office lifecycle actions on an individual (retail) profile that a plain CRUD endpoint cannot do
 * safely. Lives outside {@link ParticipantService} for the same reason onboarding does — it needs
 * {@code UserService}, which already depends on ParticipantService, so hosting it there would cycle.
 */
public interface IndividualProfileService {

	/**
	 * Permanently deletes an individual profile — its single login AND the participant itself, because an
	 * individual IS its one user (deleting only the user would strand a login-less profile). Refuses,
	 * changing nothing, if the profile is not an individual, still has linked accounts, or still has money
	 * in flight — so no history or funds are ever orphaned.
	 */
	void deleteProfile(String clientId);
}
