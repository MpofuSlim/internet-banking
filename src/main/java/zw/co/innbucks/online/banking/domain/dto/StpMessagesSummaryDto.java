package zw.co.innbucks.online.banking.domain.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * The messages page's tile counts — the work-queue tiles (failed inbound, held outbound, awaiting
 * approval) plus the daily-pulse tiles (received / sent / settled today). The failed count folds
 * ERROR in with FAILED — to ops both mean "this payment needs a human" — and is INBOUND only: the
 * outbound path never writes either status, so an outbound equivalent would be a tile that is
 * permanently zero. It is also WINDOWED to the messages date-range cap: failures older than the
 * repair feature itself will never be actioned here, and an all-time count only grows into a
 * number nobody reads.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StpMessagesSummaryDto {

	private long failedInbound;
	private long heldOutbound;
	private long settledToday;
	private long receivedToday;
	private long sentToday;
	private long awaitingApproval;

}
