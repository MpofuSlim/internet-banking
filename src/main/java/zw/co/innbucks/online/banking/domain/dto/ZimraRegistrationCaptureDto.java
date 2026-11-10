package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * What a corporate sends to nominate its ZIMRA registration: the TIN and the WHOLE set of account ids that
 * may pay its domestic tax. Deliberately nothing else — the participant is the active profile, the taxpayer
 * name comes from the server-side verify, and both are the server's to decide.
 *
 * <p>The back office registering the BANK's accounts sends {@code accounts} (numbers) instead of
 * {@code accountIds}: its accounts are not linked rows until ZIMRA accepts them. The service refuses a
 * capture carrying the other channel's field, and an empty set, so neither list is bean-validated here.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ZimraRegistrationCaptureDto {

	@NotBlank(message = "TIN is required")
	private String       tin;

	private List<String> accountIds;

	private List<Account> accounts;

	/** An account the back office typed in. Only these two values are ever taken from the browser. */
	@Data
	@Builder
	@NoArgsConstructor
	@AllArgsConstructor
	@JsonIgnoreProperties(ignoreUnknown = true)
	public static class Account {

		private String accountNumber;
		/** Optional, and only meaningful for a general-ledger account. */
		private String branchCode;
	}
}
