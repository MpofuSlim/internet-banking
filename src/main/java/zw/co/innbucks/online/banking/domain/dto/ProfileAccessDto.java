package zw.co.innbucks.online.banking.domain.dto;

import lombok.Builder;
import lombok.Data;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;

import java.time.LocalDateTime;
import java.util.List;

/**
 * One profile a user can act at — read by the back office Profile Access card, the topbar profile
 * switcher and the My Profiles page alike, so all three always agree on who can reach what.
 *
 * The user's HOME profile appears here too, with {@code home = true} and a null {@code linkId}: it is not a
 * link row, it lives on the user record. That is what lets a caller render "home + links" as one list while
 * still refusing to let the back office suspend or remove the home membership.
 */
@Data
@Builder
public class ProfileAccessDto {

	/** Null for the default profile — there is no link row to act on. */
	private String          linkId;
	private String          participantId;
	private String          participantName;
	private ParticipantType participantType;

	/** True for the user's own participant; false for a granted link. */
	private boolean         home;

	/** A suspended link stays listed and reversible, but cannot be switched into. Always true for home. */
	private boolean         active;

	/** Client permission suffixes (ACCOUNT_BALANCE, …) — the mandate the user holds AT this profile. */
	private List<String>    permissions;

	/** Whether the user may approve AT this profile — decides if a pending count is shown at all. */
	private boolean         canApprove;

	/**
	 * Actions still awaiting a decision at this profile. Populated ONLY for the My Profiles overview, and
	 * ONLY when {@link #canApprove} — telling someone how much work is waiting where they have no authority
	 * to act is noise, and it leaks the profile's activity level to a view-only user.
	 */
	private Long            pendingApprovals;

	private int             accountCount;

	private String          linkedBy;

	/** Display name of the back office operator who granted the access — never their raw id. */
	private String          linkedByName;

	private LocalDateTime   linked;
}
