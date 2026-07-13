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
}
