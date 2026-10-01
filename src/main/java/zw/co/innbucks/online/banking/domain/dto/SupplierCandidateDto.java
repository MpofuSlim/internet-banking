package zw.co.innbucks.online.banking.domain.dto;

import lombok.Builder;
import lombok.Data;

/**
 * A corporate credit may still add to an anchor's approved supplier list — the options in the add
 * modal's picker. Already filtered server-side (active corporates, not the anchor itself, not already
 * listed), so the operator cannot pick something the service would only reject.
 */
@Data
@Builder
public class SupplierCandidateDto {

	private String id;
	private String name;
}
