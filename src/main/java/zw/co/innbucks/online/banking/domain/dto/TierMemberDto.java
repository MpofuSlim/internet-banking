package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

// Read-only projection of a client user attached to an approval tier. Inlined on
// ApprovalTierDto so the UI can render member chips without a second round-trip.
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder(toBuilder = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class TierMemberDto {

	private String userId;
	private String firstName;
	private String lastName;
	private String email;
}
