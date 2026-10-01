package zw.co.innbucks.online.banking.domain.dto;

import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** One row of an anchor's approved supplier list, as the back office card renders it. */
@Data
@Builder
public class DebtorSupplierDto {

	private String        id;
	private String        supplierParticipantId;
	private String        supplierName;
	/**
	 * Whether credit has set the supplier up yet (enabled as a supplier with rates). The list is captured
	 * BEFORE setup, so "listed but not set up" is the normal state of a fresh entry — the card says so
	 * rather than leaving credit to wonder why the supplier still cannot submit.
	 */
	private boolean       supplierEnabled;
	private BigDecimal    suggestedDiscountRate;
	private BigDecimal    suggestedFeeRate;
	private String        capturedByName;
	private LocalDateTime created;
}
