package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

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

	/**
	 * CORPORATE or INDIVIDUAL — the only thing the browser is missing to build a link back to the
	 * client, because the two live under different back-office paths.
	 *
	 * <p>Populated only when ONE request is read (the request page, which is where the link is). The
	 * queue leaves it null on purpose: it would cost a participant lookup per row on the busiest read
	 * in this subsystem, and the queue already names the client in a column.
	 */
	private String clientType;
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
	/** Bulk onboarding only: JSON, one entry per row of the file (applied or not, and the client created). */
	private String outcome;

	private LocalDateTime processed;
	/** Full names of who approved / rejected, newest first. */
	private List<String> approvedBy;
	private List<String> rejectedBy;
	private LocalDateTime created;
	private LocalDateTime updated;

	/** True when the viewer captured this request — the queue hides an approve button they cannot use. */
	private boolean ownRequest;
}
