package zw.co.innbucks.online.banking.service;

/** What re-validating a live session against the database concluded. */
public enum SessionStatus {

	/** Nothing has changed. The overwhelmingly common answer. */
	VALID,

	/**
	 * The user's mandate changed since they signed in (a permission or role granted or, more importantly,
	 * REVOKED). The principal has been re-issued with their current authorities — they stay signed in and
	 * keep working, they simply now hold exactly what they are supposed to hold.
	 */
	MANDATE_REFRESHED,

	/**
	 * The session was acting as another profile and may no longer. It has been returned to the user's own
	 * profile, which is somewhere they are always entitled to be.
	 */
	RETURNED_TO_OWN_PROFILE,

	/** The account is deactivated or deleted. The session must END — this is the emergency stop. */
	ACCOUNT_INVALID
}
