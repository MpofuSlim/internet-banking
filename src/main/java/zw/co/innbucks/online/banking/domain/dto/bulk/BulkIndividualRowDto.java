package zw.co.innbucks.online.banking.domain.dto.bulk;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** One individual from an uploaded file: what single onboarding takes, plus the accounts to link. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class BulkIndividualRowDto {

	/** The row's number in the file as a spreadsheet shows it (the header is row 1). */
	private int                  row;
	private String               firstName;
	private String               lastName;
	private String               email;
	private String               msisdn;
	private String               username;
	private Boolean              transactionConfirmationEnabled;
	private List<BulkAccountDto> accounts;
}
