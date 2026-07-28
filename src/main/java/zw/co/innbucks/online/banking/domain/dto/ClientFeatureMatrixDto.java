package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;

/** One row of the back office feature matrix: a feature and its availability to each client type. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ClientFeatureMatrixDto {

	private ClientFeature feature;
	private String        label;
	private String        description;
	private boolean       clientOverridable;
	private boolean       corporateEnabled;
	private boolean       individualEnabled;
}
