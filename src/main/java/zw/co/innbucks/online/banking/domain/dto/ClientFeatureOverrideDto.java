package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;

/**
 * One overridable feature as it stands for a single client: what the client's type allows, whether an
 * exception has been recorded for this client, and the value that actually applies.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ClientFeatureOverrideDto {

	private ClientFeature feature;
	private String        label;
	private String        description;

	/** What this client's type allows — what applies when no exception is recorded. */
	private boolean       typeEnabled;

	/** The exception recorded for this client, or null when it simply follows its type. */
	private Boolean       override;

	/** What actually applies: the override when present, otherwise the type rule. */
	private boolean       effectiveEnabled;
}
