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
