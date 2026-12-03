package zw.co.innbucks.online.banking.domain.dto.bulk;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** The payload of a BULK_ONBOARD_INDIVIDUALS change request: the checked rows of one file. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class BulkIndividualOnboardingPayload {

	private String                     fileName;
	private List<BulkIndividualRowDto> rows;
}
