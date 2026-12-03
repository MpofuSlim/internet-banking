package zw.co.innbucks.online.banking.domain.dto.bulk;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * The answer to a bulk check or submit. {@code responseCode} follows the action replies: "00" ready (a
 * check) or applied (a submit with the second-person check off), "003" submitted for approval, and
 * "06" refused — with {@code fileErrors} for a file that could not be read at all, or the rows'
 * {@code errors} for a file that was read but cannot go ahead. Nothing is submitted unless every row is ok.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BulkOnboardingReportDto {

	private String                 responseCode;
	private String                 responseDescription;
	/** The change request a submit created (its id in the Client approvals queue), when one was. */
	private String                 requestId;
	private String                 clientType;
	private String                 fileName;
	private int                    rowCount;
	private boolean                valid;
	private List<String>           fileErrors;
	private List<BulkRowReportDto> rows;
}
