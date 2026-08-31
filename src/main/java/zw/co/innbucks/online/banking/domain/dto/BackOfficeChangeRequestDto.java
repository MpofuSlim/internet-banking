package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * What the checker queue and the request detail panel see. The payload and the before-snapshot ride
 * along as JSON so the page can render a field-level old/new diff — MASKED first (see the mapper):
 * a request is read by more people than may act on it, and a captured password or token has no
 * business on anybody's screen.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class BackOfficeChangeRequestDto {

	private String id;
	private String operation;
	private String status;
	private String clientId;
	private String clientName;
	private String targetId;
	private String displayName;

	/** The maker's user id and their name — the queue names a person, not a UUID. */
	private String maker;
	private String makerName;

	private String payload;
	private String beforeSnapshot;
	private String rejectedReason;
	private String createdResourceId;
	private String failureMessage;

	private LocalDateTime processed;
	private LocalDateTime created;
	private LocalDateTime updated;

	/** True when the viewer captured this request — the queue hides an approve button they cannot use. */
	private boolean ownRequest;
}
