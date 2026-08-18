package zw.co.innbucks.online.banking.domain.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * One entry of the client-side debtor dropdown — id + display name, DELIBERATELY nothing else.
 * The full ParticipantDto carries the bank's per-debtor exposure limits, contact email, auth/2FA
 * posture and BankersRealm identifiers; none of that belongs on a client wire. Widening this DTO
 * widens what every client user can read — keep it to what the dropdown renders.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class DebtorOptionDto {

	private String id;
	private String name;
}
