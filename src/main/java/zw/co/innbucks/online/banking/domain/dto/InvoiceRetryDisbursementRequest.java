package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class InvoiceRetryDisbursementRequest {

	@NotBlank(message = "A reason is required to retry a disbursement")
	@Size(max = 500, message = "The reason must be 500 characters or fewer")
	private String reason;

	/**
	 * The officer's attestation that BankersRealm shows no funds moved. Only meaningful — and only
	 * accepted as a licence to retry — on an invoice whose last attempt ended with an UNKNOWN
	 * outcome; the service, not the caller, decides when it is required.
	 */
	private boolean verifiedAtBank;
}
