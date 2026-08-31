package zw.co.innbucks.online.banking.domain.enums;

/**
 * What a {@code BackOfficeChangeRequest} asks to be done once a checker approves it. The value is
 * the discriminator that selects the handler, so a future dual-controlled back office operation is
 * one value here plus one handler bean — not another copy of the approval flow.
 *
 * <p>Deliberately NOT listed, each for its own reason: creating the empty corporate shell (inert —
 * it has no users, no accounts and issues no credentials, so there is nothing yet to defraud);
 * password reset (client-initiated, and holding it for approval locks a client out of their own
 * account); invoice-discounting facility configuration (it already has its own separation, where
 * sizing a facility is an effectively admin-only permission held apart from reviewing the invoices
 * drawn against it); and per-client feature overrides (that screen IS the ops kill switch — putting
 * an approval in front of it would delay incident response).
 */
public enum BackOfficeOperation {

	// ----- onboarding (Action.CLIENT_ONBOARDING) -----
	/** Creates the User + Credential. The credentials email fires from the handler, never at capture. */
	CREATE_CORPORATE_USER,
	LINK_CLIENT_ACCOUNT,
	CONFIGURE_APPROVAL_TIERS,
	/** Participant + user + credentials in one call, so the CREATE itself is gated. */
	CREATE_INDIVIDUAL_CLIENT,

	// ----- maintenance (Action.CLIENT_MAINTENANCE) -----
	UPDATE_CLIENT_DETAILS,
	CHANGE_CLIENT_STATUS,
	UPDATE_USER_DETAILS,
	UPDATE_USER_PERMISSIONS,
	CHANGE_USER_STATUS,
	UNLINK_CLIENT_ACCOUNT,
	DELETE_CORPORATE_USER,
	CONVERT_TO_INDIVIDUAL,
	GRANT_PROFILE_ACCESS,
	UPDATE_PROFILE_ACCESS_PERMISSIONS,
	CHANGE_PROFILE_ACCESS_STATUS,
	REVOKE_PROFILE_ACCESS,
	DELETE_INDIVIDUAL_PROFILE,
}
