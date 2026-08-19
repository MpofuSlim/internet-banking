package zw.co.innbucks.online.banking.domain.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * An STP message action request as the portal sees it. {@code makerName} is resolved from the
 * request's createdBy so the approval panel can enforce (and show) maker ≠ checker; {@code maker}
 * stays the raw user id for the client-side "is this me?" check.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StpMessageActionDto {

	private String        id;
	private String        swiftMessageId;
	private String        actionType;
	private String        status;
	private String        paymentReference;
	private BigDecimal    amount;
	private String        currency;
	private String        reason;
	/** Whitelist-filtered JSON of proposed field changes — REPAIR only; drives the checker's before→after diff. */
	private String        proposedChanges;
	private String        failureMessage;
	private String        maker;
	private String        makerName;
	private LocalDateTime created;
	/** Last state change — for a decided request this is WHEN it was decided (history timeline). */
	private LocalDateTime updated;

}
