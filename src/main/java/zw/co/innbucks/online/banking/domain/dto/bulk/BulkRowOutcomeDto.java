package zw.co.innbucks.online.banking.domain.dto.bulk;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** What became of one row once the file was approved (stored on the change request as JSON). */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class BulkRowOutcomeDto {

	private int     row;
	private String  displayName;
	private boolean applied;
	/** The client the row created, when it was applied. */
	private String  clientId;
	/** Why it was not applied. */
	private String  message;
}
