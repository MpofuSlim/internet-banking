package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import zw.co.innbucks.core.dto.BaseDto;

import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class ApprovalTierDto extends BaseDto {

	@NotBlank(message = "Tier name is required")
	@Size(max = 100, message = "Tier name must not exceed 100 characters")
	private String                      name;

	@Min(value = 1, message = "Tier level must be at least 1")
	@Max(value = 5, message = "Tier level must not exceed 5")
	private int                         tierLevel;

	@Min(value = 1, message = "At least 1 approver is required per tier")
	private int                         requiredApprovals;

	// IDs of client users authorised to approve at this tier. Sent on save; populated
	// from the persisted set on read so the UI can show + edit the list.
	@NotEmpty(message = "Each tier needs at least one approver")
	private List<String>                memberIds;

	@Valid
	@NotEmpty(message = "At least one currency limit is required per tier")
	private List<ApprovalTierLimitDto>  limits;

	// Read-only fields (populated by mapper)
	private String                      participantId;
	private List<TierMemberDto>         members;
}
