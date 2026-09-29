package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * What a corporate sends to nominate its ZIMRA registration: the TIN and the WHOLE set of account ids that
 * may pay its domestic tax. Deliberately nothing else — the participant is the active profile, the taxpayer
 * name comes from the server-side verify, and both are the server's to decide.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ZimraRegistrationCaptureDto {

	@NotBlank(message = "TIN is required")
	private String       tin;

	@NotEmpty(message = "At least one account must be selected")
	private List<String> accountIds;
}
