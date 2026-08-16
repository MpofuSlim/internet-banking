package zw.co.innbucks.online.banking.domain.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * The messages page's work-queue tile counts. The failed count folds ERROR in with FAILED — to ops
 * both mean "this payment needs a human" — and is INBOUND only: the outbound path never writes
 * either status, so an outbound equivalent would be a tile that is permanently zero.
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
	private long awaitingApproval;

}
