package zw.co.innbucks.online.banking.domain.enums;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * One vocabulary for one operation. The queue, the request page and the client badges read their
 * labels from change-request-common.js; the emails and the in-flight refusal read {@code label()}.
 * The two lists are held together here so a checker told by email that "Add a corporate user" needs
 * approval opens a page headed exactly that — and a renamed screen label cannot quietly leave the
 * email saying something else.
 */
class BackOfficeOperationTest {

	private static final Path SCREEN_LABELS =
			Path.of("src/main/resources/static/js/controllers/backoffice/onboarding/change-request-common.js");

	private static final Pattern ENTRY = Pattern.compile("^\\s*([A-Z_]+):\\s*'([^']+)',?\\s*$");

	@Test
	void everyOperationHasALabel() {
		for (BackOfficeOperation operation : BackOfficeOperation.values()) {
			assertThat(operation.label()).as("label of %s", operation).isNotBlank();
		}
	}

	/**
	 * With dual control switched off the operation's pre-gate permission is the whole control, so every
	 * value must name one — and the individual screens' operations must answer to INDIVIDUALS_MANAGE,
	 * never to a corporate permission.
	 */
	@Test
	void everyOperationNamesThePermissionItAppliedUnderBeforeDualControl() {
		for (BackOfficeOperation operation : BackOfficeOperation.values()) {
			assertThat(operation.legacyPermission(ParticipantType.CORPORATE))
					.as("legacy permission of %s", operation).isNotNull();
		}
		assertThat(BackOfficeOperation.CONFIGURE_APPROVAL_TIERS.legacyPermission(ParticipantType.CORPORATE))
				.isEqualTo(SystemPermission.APPROVAL_TIERS_MANAGE);
		assertThat(BackOfficeOperation.CREATE_CORPORATE_USER.legacyPermission(ParticipantType.CORPORATE))
				.isEqualTo(SystemPermission.CORPORATE_USERS_MANAGE);
		assertThat(BackOfficeOperation.UPDATE_CLIENT_DETAILS.legacyPermission(ParticipantType.CORPORATE))
				.isEqualTo(SystemPermission.CORPORATE_DETAILS_MANAGE);
		assertThat(BackOfficeOperation.UPDATE_CLIENT_DETAILS.legacyPermission(ParticipantType.INDIVIDUAL))
				.isEqualTo(SystemPermission.INDIVIDUALS_MANAGE);
		assertThat(BackOfficeOperation.CHANGE_USER_STATUS.legacyPermission(ParticipantType.INDIVIDUAL))
				.isEqualTo(SystemPermission.INDIVIDUALS_MANAGE);
		// profile access and account links kept their own permission on both screens
		assertThat(BackOfficeOperation.GRANT_PROFILE_ACCESS.legacyPermission(ParticipantType.INDIVIDUAL))
				.isEqualTo(SystemPermission.PROFILE_ACCESS_MANAGE);
		assertThat(BackOfficeOperation.UNLINK_CLIENT_ACCOUNT.legacyPermission(ParticipantType.INDIVIDUAL))
				.isEqualTo(SystemPermission.CORPORATE_ACCOUNTS_MANAGE);
		// no client at all (a fresh individual) falls back to the operation's own permission
		assertThat(BackOfficeOperation.CREATE_INDIVIDUAL_CLIENT.legacyPermission(null))
				.isEqualTo(SystemPermission.INDIVIDUALS_MANAGE);
		// files of clients answer to the permission of the profile each row creates
		assertThat(BackOfficeOperation.BULK_ONBOARD_INDIVIDUALS.legacyPermission(null))
				.isEqualTo(SystemPermission.INDIVIDUALS_MANAGE);
		assertThat(BackOfficeOperation.BULK_ONBOARD_CORPORATES.legacyPermission(null))
				.isEqualTo(SystemPermission.CORPORATE_DETAILS_MANAGE);
	}

	@Test
	void labelsMatchTheScreenLabelMap() throws IOException {
		Map<String, String> screen = screenLabels();

		assertThat(screen.keySet())
				.as("OPERATION_LABELS in change-request-common.js names every BackOfficeOperation and nothing else")
				.containsExactlyInAnyOrderElementsOf(
						java.util.Arrays.stream(BackOfficeOperation.values()).map(Enum::name).toList());

		for (BackOfficeOperation operation : BackOfficeOperation.values()) {
			assertThat(operation.label())
					.as("%s must read the same in email and on screen", operation)
					.isEqualTo(screen.get(operation.name()));
		}
	}

	/** The OPERATION_LABELS object literal, one `KEY: 'label'` line per entry. */
	private static Map<String, String> screenLabels() throws IOException {
		Map<String, String> labels = new LinkedHashMap<>();
		boolean inside = false;
		for (String line : Files.readAllLines(SCREEN_LABELS, StandardCharsets.UTF_8)) {
			if (line.contains("OPERATION_LABELS: {")) {
				inside = true;
				continue;
			}
			if (!inside) {
				continue;
			}
			if (line.trim().startsWith("}")) {
				break;
			}
			var matcher = ENTRY.matcher(line);
			if (matcher.matches()) {
				labels.put(matcher.group(1), matcher.group(2));
			}
		}
		assertThat(labels).as("OPERATION_LABELS parsed from " + SCREEN_LABELS).isNotEmpty();
		return labels;
	}
}
