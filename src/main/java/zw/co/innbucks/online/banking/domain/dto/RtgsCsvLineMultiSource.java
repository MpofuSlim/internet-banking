package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.apache.commons.lang3.StringUtils;

@Data
@EqualsAndHashCode(callSuper = true)
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonPropertyOrder({"sourceAccount", "beneficiaryBank", "beneficiaryAccount", "beneficiaryName", "narration", "amount"})
public class RtgsCsvLineMultiSource extends RtgsCsvLine {

	@Override
	public boolean isValidRequest() {
		return super.isValidRequest() && StringUtils.isNotBlank(getSourceAccount());
	}
}
