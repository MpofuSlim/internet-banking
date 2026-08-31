package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * The captured form of a profile-access change while it waits for a checker.
 *
 * <p>The four profile-access endpoints each take a different body but all need the same two ids to
 * replay the call later — the user whose access it is, and (except on a first grant) the link being
 * changed. Carrying them in the payload keeps them together with the values they belong to, so the
 * handler replays exactly what the maker submitted.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ProfileAccessChangeDto {

	private String userId;

	/** The access link being changed; null on a first grant, where no link exists yet. */
	private String linkId;

	/** The profile access is being granted TO — first grant only. */
	private String participantId;

	/** The mandate at that profile — grant and permission-change only. */
	private List<String> permissions;

	/** Suspend or restore — status change only. */
	private Boolean active;
}
