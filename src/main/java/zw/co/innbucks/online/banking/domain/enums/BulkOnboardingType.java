package zw.co.innbucks.online.banking.domain.enums;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

/**
 * The two kinds of file the back office can onboard clients from. The path segment is what the
 * bulk endpoints take ({@code /api/back-office/onboarding/bulk/individuals/...}); the operation is the
 * change request a valid file becomes.
 */
public enum BulkOnboardingType {

	INDIVIDUALS("individuals", "individual", ParticipantType.INDIVIDUAL, BackOfficeOperation.BULK_ONBOARD_INDIVIDUALS),
	CORPORATES("corporates", "corporate", ParticipantType.CORPORATE, BackOfficeOperation.BULK_ONBOARD_CORPORATES);

	private final String              path;
	private final String              noun;
	private final ParticipantType     participantType;
	private final BackOfficeOperation operation;

	BulkOnboardingType(String path, String noun, ParticipantType participantType, BackOfficeOperation operation) {
		this.path = path;
		this.noun = noun;
		this.participantType = participantType;
		this.operation = operation;
	}

	public String path() {
		return path;
	}

	/** "individual" or "corporate", for sentences such as "12 corporate clients from clients.xlsx". */
	public String noun() {
		return noun;
	}

	public ParticipantType participantType() {
		return participantType;
	}

	public BackOfficeOperation operation() {
		return operation;
	}

	public static Optional<BulkOnboardingType> fromPath(String path) {
		if (path == null) {
			return Optional.empty();
		}
		var wanted = path.trim().toLowerCase(Locale.ROOT);
		return Arrays.stream(values()).filter(type -> type.path.equals(wanted)).findFirst();
	}
}
