package zw.co.innbucks.online.banking.domain.dto;

import lombok.Builder;
import lombok.Data;

/**
 * A user already at the target profile who looks like the same human as the one being linked (same email or
 * same mobile number) — almost always the separate per-profile login this feature exists to retire.
 *
 * Surfaced as a WARNING in the back office link modal, never acted on automatically: two profiles sharing an
 * email may still be two different mandates, and silently merging them would rewrite who can move money.
 * The operator links the profile, then deactivates the duplicate by hand once they are satisfied.
 */
@Data
@Builder
public class DuplicateUserDto {

	private String  userId;
	private String  fullName;
	private String  email;
	private String  msisdn;

	/** Which field collided — what the warning actually tells the operator to go and check. */
	private boolean matchedOnEmail;
	private boolean matchedOnMsisdn;
	private boolean active;
}
