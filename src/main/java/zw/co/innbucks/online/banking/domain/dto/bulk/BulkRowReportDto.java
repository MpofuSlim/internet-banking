package zw.co.innbucks.online.banking.domain.dto.bulk;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** What the check found on one row: fine, or every reason it is not — never just the first. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BulkRowReportDto {

	private int                  row;
	/** The person or company the row is about, as the screen should name it. */
	private String               displayName;
	private boolean              ok;
	private List<String>         errors;
	/** The row's accounts as the bank describes them (only those the bank recognised). */
	private List<BulkAccountDto> accounts;
}
