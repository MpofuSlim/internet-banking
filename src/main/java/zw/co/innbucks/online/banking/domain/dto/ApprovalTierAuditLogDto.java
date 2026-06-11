package zw.co.innbucks.online.banking.domain.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

// View-model row for the back-office tier audit-log timeline. Carries the resolved actor name
// (not just the raw user ID) and the precomputed human-readable diff so the UI can render a
// timeline entry without any client-side parsing.
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ApprovalTierAuditLogDto {

	private String        id;
	private LocalDateTime created;
	private String        actorUserId;
	private String        actorName;
	private String        diffSummary;
	private String        ipAddress;

}
