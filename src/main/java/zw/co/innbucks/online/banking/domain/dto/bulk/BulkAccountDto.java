package zw.co.innbucks.online.banking.domain.dto.bulk;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import zw.co.innbucks.core.dto.enums.Currency;

/**
 * One account of a row, as the BANK described it when the file was checked — never as typed. The name
 * is the account holder's name at the bank, which is what a checker compares with the client's name:
 * nobody can eyeball two hundred look-ups, so the request carries them for the checker to read.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class BulkAccountDto {

	private String   accountNumber;
	/** The holder's name according to the bank. */
	private String   name;
	private String   accountType;
	private Currency currency;
	private String   mobileNumber;
}
