package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import zw.co.innbucks.online.banking.util.HeldWalletState;
import zw.co.innbucks.online.banking.util.WalletLegVerdict;

@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class WalletOutcomeSettleRequest {

	/** PAID or DECLINED; the service refuses IN_PROGRESS. */
	@NotNull(message = "Choose what became of the transfer")
	private WalletLegVerdict verdict;

	/** Goes to the audit record only — never onto the customer-visible transaction. */
	@NotBlank(message = "A reason is required to settle a transfer")
	@Size(max = 500, message = "The reason must be 500 characters or fewer")
	private String reason;

	/**
	 * The officer's attestation that they checked the system that holds the answer (the wallet platform, or
	 * the bank for a claimed bank credit). The service, not the caller, enforces it.
	 */
	private boolean verified;

	/**
	 * The state the officer was shown, and so checked. The service refuses the settle when the payment has moved
	 * on since (the job or a colleague), or a verdict on the wallet debit would be applied to the bank credit.
	 */
	@NotNull(message = "Reload the payment and check it again")
	private HeldWalletState expectedState;
}
