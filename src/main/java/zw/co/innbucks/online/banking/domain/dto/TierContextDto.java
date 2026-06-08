package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

// Live tier context for a single TIERED queued action — drives the client-side stepper on the
// transaction detail page and similar surfaces. Built fresh on each request (no caching) so
// the user sees up-to-date approval state.
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder(toBuilder = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class TierContextDto {

	private Integer        currentTier;       // null in parallel mode — every tier is "current"
	private Integer        requiredTier;
	private boolean        parallel;          // true if the action runs in parallel mode
	private List<TierSlot> tiers;             // 1..requiredTier
	private List<TierEvent> events;           // approval/rejection events in chronological order
	private boolean        currentUserCanApprove;

	@Data
	@NoArgsConstructor
	@AllArgsConstructor
	@Builder(toBuilder = true)
	public static class TierSlot {
		private int     tierLevel;
		private String  name;                 // e.g. "Operations"
		private String  approverGroupName;    // e.g. "Finance Officers"
		private int     requiredApprovals;
		private int     memberCount;
		private List<String> memberNames;     // null if disabled via config (kept for compatibility)
		private List<TierMember> members;     // per-member approval state; null if names disabled
		private long    approvedCount;
	}

	// A tier's approver with their state on THIS action, matched by user id (not name) so the
	// stepper can mark who has approved / rejected vs who is still pending.
	@Data
	@NoArgsConstructor
	@AllArgsConstructor
	@Builder(toBuilder = true)
	public static class TierMember {
		private String name;
		private String status;                // APPROVED / REJECTED / PENDING
	}

	@Data
	@NoArgsConstructor
	@AllArgsConstructor
	@Builder(toBuilder = true)
	public static class TierEvent {
		private int           tierLevel;
		private String        actorName;
		private String        status;         // APPROVED / REJECTED
		private LocalDateTime timestamp;
	}
}
