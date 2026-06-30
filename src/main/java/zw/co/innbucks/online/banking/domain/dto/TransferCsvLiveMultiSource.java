package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.apache.commons.lang3.StringUtils;

@Data
@EqualsAndHashCode(callSuper = true)
@JsonIgnoreProperties(ignoreUnknown = true)
// @JsonPropertyOrder documents the canonical template column order. Parsing is by header NAME
// (Util.readCsvByHeader), so this order is not load-bearing for reading — columns may be reordered,
// and the optional branch columns may be omitted, without shifting the account/amount values.
@JsonPropertyOrder({"sourceAccount", "sourceAccountBranch", "beneficiaryAccount",
		"destinationAccountBranch", "narration", "amount"})
public class TransferCsvLiveMultiSource extends TransferCsvLive {

	// Optional per-row branch codes for GL-to-GL internal transfers, where BankersRealm cannot derive
	// the branch from the account number. Left blank for ordinary accounts (BR derives the branch);
	// populated only for GL rows. Header columns: source_account_branch, destination_account_branch.
	private String sourceAccountBranch;
	private String destinationAccountBranch;

	@Override
	public boolean isValidRequest() {
		return super.isValidRequest() && StringUtils.isNotBlank(getSourceAccount());
	}
}
