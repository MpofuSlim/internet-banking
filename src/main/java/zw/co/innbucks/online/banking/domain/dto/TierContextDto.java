package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

// Approval-progress context for a single TIERED queued action under the authority-threshold
// model: the amount fixes ONE required authority level and ONE quorum; anyone at or above that
// level can provide one of the approvals. Drives the client-side progress panel on the
// transaction detail page. Built fresh on each request (no caching).
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder(toBuilder = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class TierContextDto {

	private Integer requiredLevel;            // authority level this action's amount demands
	private String  requiredLevelName;        // e.g. "Executive"
	private int     requiredApprovals;        // quorum at that level
	private long    approvedCount;            // qualified approvals collected so far
	private int     qualifyingApproverCount;  // users at or above the required level

	// Qualifying approvers with their state on THIS action. Null when the
	// show-approver-names-to-initiator config is off (counts above still populate).
	private List<TierMember> qualifyingApprovers;

	private List<TierEvent> events;           // approval/rejection events, chronological
	private boolean currentUserCanApprove;

	@Data
	@NoArgsConstructor
	@AllArgsConstructor
	@Builder(toBuilder = true)
	public static class TierMember {
		private String  name;
		private Integer authorityLevel;
		private String  levelName;            // e.g. "Operations" — the member's own level
		private String  status;               // APPROVED / REJECTED / PENDING on this action
	}

	@Data
	@NoArgsConstructor
	@AllArgsConstructor
	@Builder(toBuilder = true)
	public static class TierEvent {
		private Integer       authorityLevel; // the actor's level; null for back-office staff
		private String        actorName;
		private String        status;         // APPROVED / REJECTED
		private LocalDateTime timestamp;
	}
}
