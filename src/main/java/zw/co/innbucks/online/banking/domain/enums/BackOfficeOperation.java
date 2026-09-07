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
	CREATE_CORPORATE_USER("Add a corporate user"),
	LINK_CLIENT_ACCOUNT("Link an account"),
	CONFIGURE_APPROVAL_TIERS("Set approval tiers"),
	/** Participant + user + credentials in one call, so the CREATE itself is gated. */
	CREATE_INDIVIDUAL_CLIENT("Onboard an individual client"),

	// ----- maintenance (Action.CLIENT_MAINTENANCE) -----
	UPDATE_CLIENT_DETAILS("Change client details"),
	CHANGE_CLIENT_STATUS("Change client status"),
	UPDATE_USER_DETAILS("Change user details"),
	UPDATE_USER_PERMISSIONS("Change user permissions"),
	CHANGE_USER_STATUS("Change user status"),
	UNLINK_CLIENT_ACCOUNT("Unlink an account"),
	DELETE_CORPORATE_USER("Delete a corporate user"),
	CONVERT_TO_INDIVIDUAL("Convert to an individual client"),
	GRANT_PROFILE_ACCESS("Grant access to another profile"),
	UPDATE_PROFILE_ACCESS_PERMISSIONS("Change another profile’s permissions"),
	CHANGE_PROFILE_ACCESS_STATUS("Change profile access status"),
	REVOKE_PROFILE_ACCESS("Remove access to another profile"),
	DELETE_INDIVIDUAL_PROFILE("Delete an individual profile");

	// The words the screens use: the queue, the request page and the client badges read the same
	// list from change-request-common.js, and BackOfficeOperationTest holds the two together. Emails
	// and refusals say it the same way, so a checker told "Add a corporate user" needs approval opens
	// a page headed exactly that, never a title-cased enum ("Create Corporate User") to translate.
	private final String label;

	BackOfficeOperation(String label) {

		this.label = label;
	}

	public String label() {

		return label;
	}
}
