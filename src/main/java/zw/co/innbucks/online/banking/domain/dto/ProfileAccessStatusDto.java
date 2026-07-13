package zw.co.innbucks.online.banking.domain.dto;

import lombok.Data;

/** Suspend ({@code active = false}) or restore ({@code active = true}) a user's access to a profile. */
@Data
public class ProfileAccessStatusDto {

	private boolean active;
}
