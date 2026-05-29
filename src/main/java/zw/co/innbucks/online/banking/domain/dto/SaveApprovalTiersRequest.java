package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

// Replace-all-tiers request body for PUT /api/v1/back-office/approval-tiers/{participantId}.
// The full tier list is sent every time; saveTiers() soft-deletes any tiers not present in
// the request, updates existing ones (by id), and inserts new ones.
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder(toBuilder = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class SaveApprovalTiersRequest {

	@Valid
	@NotEmpty(message = "At least one approval tier is required")
	private List<ApprovalTierDto> tiers;
}
