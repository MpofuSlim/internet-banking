package zw.co.innbucks.online.banking.domain.enums;

import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.APPROVAL_TIERS_MANAGE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.CORPORATE_ACCOUNTS_MANAGE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.CORPORATE_DETAILS_MANAGE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.CORPORATE_USERS_MANAGE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.INDIVIDUALS_MANAGE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.PROFILE_ACCESS_MANAGE;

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
	CREATE_CORPORATE_USER("Add a corporate user", CORPORATE_USERS_MANAGE),
	LINK_CLIENT_ACCOUNT("Link an account", CORPORATE_ACCOUNTS_MANAGE),
	CONFIGURE_APPROVAL_TIERS("Set approval tiers", APPROVAL_TIERS_MANAGE),
	/** Participant + user + credentials in one call, so the CREATE itself is gated. */
	CREATE_INDIVIDUAL_CLIENT("Onboard an individual client", INDIVIDUALS_MANAGE),
	/**
	 * A file of individuals, each with their accounts: one request, one approval, one row at a time on
	 * apply. Each row is exactly CREATE_INDIVIDUAL_CLIENT followed by LINK_CLIENT_ACCOUNT per account.
	 */
	BULK_ONBOARD_INDIVIDUALS("Onboard individual clients from a file", INDIVIDUALS_MANAGE),
	/**
	 * A file of corporates, each with their accounts. Unlike the single corporate shell (inert, so not
	 * gated), a row here also links accounts — which IS gated on its own — so the whole file is.
	 */
	BULK_ONBOARD_CORPORATES("Onboard corporate clients from a file", CORPORATE_DETAILS_MANAGE),

	// ----- maintenance (Action.CLIENT_MAINTENANCE) -----
	UPDATE_CLIENT_DETAILS("Change client details", CORPORATE_DETAILS_MANAGE),
	CHANGE_CLIENT_STATUS("Change client status", CORPORATE_DETAILS_MANAGE),
	UPDATE_USER_DETAILS("Change user details", CORPORATE_USERS_MANAGE),
	UPDATE_USER_PERMISSIONS("Change user permissions", CORPORATE_USERS_MANAGE),
	CHANGE_USER_STATUS("Change user status", CORPORATE_USERS_MANAGE),
	UNLINK_CLIENT_ACCOUNT("Unlink an account", CORPORATE_ACCOUNTS_MANAGE),
	DELETE_CORPORATE_USER("Delete a corporate user", CORPORATE_USERS_MANAGE),
	CONVERT_TO_INDIVIDUAL("Convert to an individual client", INDIVIDUALS_MANAGE),
	GRANT_PROFILE_ACCESS("Grant access to another profile", PROFILE_ACCESS_MANAGE),
	UPDATE_PROFILE_ACCESS_PERMISSIONS("Change another profile’s permissions", PROFILE_ACCESS_MANAGE),
	CHANGE_PROFILE_ACCESS_STATUS("Change profile access status", PROFILE_ACCESS_MANAGE),
	REVOKE_PROFILE_ACCESS("Remove access to another profile", PROFILE_ACCESS_MANAGE),
	DELETE_INDIVIDUAL_PROFILE("Delete an individual profile", INDIVIDUALS_MANAGE);

	// The words the screens use: the queue, the request page and the client badges read the same
	// list from change-request-common.js, and BackOfficeOperationTest holds the two together. Emails
	// and refusals say it the same way, so a checker told "Add a corporate user" needs approval opens
	// a page headed exactly that, never a title-cased enum ("Create Corporate User") to translate.
	private final String label;

	/**
	 * The permission this change applied under before it was captured for approval — the one the
	 * screen's URL demanded on the build before dual control. Still required while dual control is
	 * switched OFF: with no checker, the capture authority alone would let one officer apply every
	 * client change inline, including a rewrite of who may authorise a client's payments, which used
	 * to sit behind its own permission. Off must mean exactly what the previous build did.
	 */
	private final SystemPermission legacyPermission;

	BackOfficeOperation(String label, SystemPermission legacyPermission) {

		this.label = label;
		this.legacyPermission = legacyPermission;
	}

	public String label() {

		return label;
	}

	/**
	 * The pre-dual-control permission for this change against a client of the given type. The
	 * corporate and individual screens shared the details, status and user-status operations but
	 * never the permission — an individual's record answered to {@code INDIVIDUALS_MANAGE}, so that
	 * split is kept here rather than letting a corporate permission reach an individual's profile.
	 */
	public SystemPermission legacyPermission(ParticipantType targetType) {

		if (ParticipantType.INDIVIDUAL == targetType
				&& (CORPORATE_DETAILS_MANAGE == legacyPermission || CORPORATE_USERS_MANAGE == legacyPermission)) {
			return INDIVIDUALS_MANAGE;
		}
		return legacyPermission;
	}
}
