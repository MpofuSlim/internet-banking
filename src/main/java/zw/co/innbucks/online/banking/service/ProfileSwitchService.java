package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.online.banking.domain.dto.ProfileAccessDto;

/**
 * Swaps the profile a session is acting as, without a re-login.
 *
 * Identity was already proved at login (password + 2FA); a switch is an authorisation question, not an
 * identity one, so it re-validates the link server-side on every call instead of re-challenging the human.
 */
public interface ProfileSwitchService {

	/**
	 * Switches the current session to {@code targetParticipantId} and returns the profile now active.
	 *
	 * @throws zw.co.innbucks.core.exception.ValidationException if the feature is off, the target is not the
	 *         user's default profile and carries no ACTIVE link, or the profile is missing/inactive. Every
	 *         refusal is audited as DENIED before it throws.
	 */
	ProfileAccessDto switchProfile(String targetParticipantId);

	/**
	 * Is the session's CURRENT active profile still one this user may act as?
	 *
	 * Re-asked on every request by {@link zw.co.innbucks.online.banking.security.interceptor.ActiveProfileInterceptor}
	 * for a switched-in session, because the answer can change underneath a live session: access suspended or
	 * revoked, the user deactivated, the feature switched off. Always true when the active profile is the
	 * user's own — that is not access anyone can take away here.
	 */
	boolean isActiveProfileStillPermitted();

	/**
	 * Re-issues the principal for the user's OWN profile, with their own mandate. The way back from a profile
	 * they may no longer act as — always available, since nobody can revoke a user's access to themselves.
	 */
	void returnToHomeProfile();
}
