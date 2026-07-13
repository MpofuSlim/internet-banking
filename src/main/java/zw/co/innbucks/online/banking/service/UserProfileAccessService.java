package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.online.banking.domain.dto.ProfileAccessDto;
import zw.co.innbucks.online.banking.domain.dto.DuplicateUserDto;
import zw.co.innbucks.online.banking.domain.dto.LinkableProfileDto;
import zw.co.innbucks.online.banking.domain.model.UserProfileAccess;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Multi-profile access: which profiles a user may act at, beyond their home one, and with what mandate.
 *
 * Every mutator here is a discrete, permission-gated, audited operation taking a simple payload. That shape
 * is deliberate — when back-office maker-checker (CR-03) lands, it wraps these calls as-is rather than
 * needing them unpicked.
 */
public interface UserProfileAccessService {

	/**
	 * Grants a user access to an additional profile.
	 *
	 * @param permissionSuffixes the mandate AT that profile (ACCOUNT_BALANCE, …) — independent of the
	 *                           user's mandate at home, which is the point of the feature.
	 * @throws zw.co.innbucks.core.exception.ValidationException if the feature is off, the user is not a
	 *         client user, the profile is missing/inactive, it is already the user's default profile, or a
	 *         link already exists (suspended links are reactivated, never duplicated).
	 */
	ProfileAccessDto grantAccess(String userId, String participantId, Set<String> permissionSuffixes);

	/**
	 * Changes the mandate a user holds at ONE linked profile; the others are untouched.
	 *
	 * {@code userId} is not decoration: every mutator verifies the access row actually belongs to that user,
	 * so a stale or mistyped linkId cannot rewrite someone else's authority to move money.
	 */
	ProfileAccessDto updateAccess(String userId, String linkId, Set<String> permissionSuffixes);

	/**
	 * Suspends or restores a link. A suspended link keeps its history and stays reversible but cannot be
	 * switched into — the switch re-reads it from the database on every call.
	 */
	ProfileAccessDto setAccessActive(String userId, String linkId, boolean active);

	/** Soft-deletes the link. The audit trail keeps the record that the access once existed. */
	void revokeAccess(String userId, String linkId);

	/**
	 * Default profile plus EVERY link, active or suspended — the back office Profile Access card, which must
	 * show a suspended link in order to offer restoring it.
	 */
	List<ProfileAccessDto> getProfileAccess(String userId);

	/**
	 * Default profile plus only the links that can be switched into right now — the topbar switcher and the
	 * My Profiles page. A single-profile user gets exactly one entry (their home), which is what lets the
	 * UI keep today's plain profile name for them.
	 */
	List<ProfileAccessDto> getSwitchableProfiles(String userId);

	/**
	 * The live, ACTIVE link for a (user, profile) pair, straight from the database.
	 * The authorisation gate for both the switch and every cross-profile read — never trust a client-supplied
	 * participantId, and never trust a principal built before the link was suspended.
	 */
	Optional<UserProfileAccess> findActiveAccess(String userId, String participantId);

	/** Users at the target profile who share this user's email or mobile — the duplicate-login warning. */
	List<DuplicateUserDto> findPossibleDuplicateUsers(String userId, String targetParticipantId);

	/**
	 * The profiles still available to link this user to: ACTIVE participants of any client type — corporate
	 * OR individual — minus their default profile and anything already linked. Never filtered to CORPORATE: a
	 * business owner's personal profile is a legitimate target.
	 */
	List<LinkableProfileDto> getLinkableProfiles(String userId);

	/**
	 * The My Profiles overview: switchable profiles enriched with account counts and — only where the user
	 * may actually approve — the number of actions waiting there. Scoped to the CALLER; there is no
	 * client-supplied profile id to probe.
	 */
	List<ProfileAccessDto> getProfileOverview(String userId);
}
