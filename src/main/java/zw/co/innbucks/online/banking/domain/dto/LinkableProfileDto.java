package zw.co.innbucks.online.banking.domain.dto;

import lombok.Builder;
import lombok.Data;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;

/**
 * A profile the back office may still grant this user access to — the options in the link modal's picker.
 *
 * Already filtered server-side to active, non-back-office participants that are neither the user's home
 * profile nor already linked, so the operator cannot pick something the service would only reject.
 */
@Data
@Builder
public class LinkableProfileDto {

	private String          id;
	private String          name;
	/** CORPORATE or INDIVIDUAL — shown as a badge, since a personal profile can be linked too. */
	private ParticipantType participantType;
}
