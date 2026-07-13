package zw.co.innbucks.online.banking.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

/** Back office grants a user access to an additional profile. */
@Data
public class GrantProfileAccessDto {

	@NotBlank(message = "Profile is required")
	private String       participantId;

	/**
	 * Client permission suffixes (ACCOUNT_BALANCE, …) — the mandate AT this profile, which may differ from
	 * the user's mandate at home. An empty list is legitimate: it grants sign-in only.
	 */
	@NotNull(message = "Permissions list is required")
	private List<String> permissions;
}
