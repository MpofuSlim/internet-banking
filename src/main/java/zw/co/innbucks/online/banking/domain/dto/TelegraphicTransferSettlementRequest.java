package zw.co.innbucks.online.banking.domain.dto;

import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;

/** Back-office confirmation that a telegraphic transfer has been settled off-system. */
@Data
public class TelegraphicTransferSettlementRequest {

	/** Optional note recorded on the review timeline. */
	private String comment;

	/** Upload-first attachment session ids carrying the SWIFT/MT103 settlement proof (at least one). */
	@NotEmpty(message = "The SWIFT message document is required")
	private List<String> swiftMessageSessionIds;
}
