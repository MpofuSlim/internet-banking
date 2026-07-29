package zw.co.innbucks.online.banking.template;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Structural guard on every layout-decorated template: the {@code <div layout:fragment="content">}
 * element must be balanced, so it still encloses everything the page author put inside it.
 * <p>
 * WHY THIS EXISTS. One stray {@code </div>} closes the content fragment early. The layout dialect
 * then renders only what precedes the premature close and DISCARDS the rest — silently. The page
 * still loads, still looks right, and the browser reports nothing. What disappears is whatever sits
 * at the bottom of these pages, which by convention is the MODALS: the shared confirm dialog and any
 * page-specific dialog.
 * <p>
 * The failure that follows is invisible in every direction. helper.js {@code confirmationPrompt()}
 * calls {@code $('#confirmationDialog').modal("show")}; on an empty jQuery set that is a no-op, not
 * an error. So every button routed through a confirmation — reset password, activate, deactivate,
 * delete — becomes dead on click: no dialog, no request, no toast, no console error, nothing in the
 * server log. It reached production once (1.2.0, corporate-user.html) and killed back-office password
 * resets for a day; the only symptom anyone could report was "nothing happens".
 * <p>
 * A balance check is crude but it is exactly the defect: Thymeleaf parses the FILE as well-formed
 * markup, so an imbalance confined to the content region is the signature of a close landing in the
 * wrong place rather than of a missing tag.
 */
class TemplateLayoutStructureTest {

	private static final Path TEMPLATE_ROOT = Path.of("src/main/resources/templates");

	private static final Pattern HTML_COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
	private static final Pattern SCRIPT_BLOCK = Pattern.compile("<script\\b.*?</script>", Pattern.DOTALL);
	private static final Pattern DIV_OPEN     = Pattern.compile("<div\\b");
	private static final Pattern DIV_CLOSE    = Pattern.compile("</div>");

	@Test
	void everyContentFragmentIsBalanced() throws IOException {

		List<String> offenders = new ArrayList<>();

		try (Stream<Path> files = Files.walk(TEMPLATE_ROOT)) {
			for (Path template : files.filter(f -> f.toString().endsWith(".html")).toList()) {
				String region = contentFragmentRegion(Files.readString(template));

				if (region == null) {
					continue;   // not a layout-decorated page (a fragment, or a standalone auth page)
				}

				int balance = count(DIV_OPEN, region) - count(DIV_CLOSE, region);

				if (balance != 0) {
					offenders.add("%s (balance %+d)".formatted(TEMPLATE_ROOT.relativize(template), balance));
				}
			}
		}

		assertThat(offenders)
				.as("""
						Unbalanced <div> inside layout:fragment="content". A surplus </div> closes the \
						fragment early and the layout dialect silently DROPS everything after it — \
						typically the confirm dialog and other modals at the foot of the page, leaving \
						every confirmation-driven button dead on click with no error anywhere.""")
				.isEmpty();
	}

	/**
	 * The markup between the content fragment's opening tag and the next {@code layout:fragment}
	 * (the trailing script section), with comments and scripts stripped so markup quoted inside them
	 * cannot skew the count. Null when the template declares no content fragment.
	 */
	private String contentFragmentRegion(String template) {

		String stripped = SCRIPT_BLOCK.matcher(HTML_COMMENT.matcher(template).replaceAll(""))
				.replaceAll("");

		int contentAttribute = stripped.indexOf("layout:fragment=\"content\"");
		if (contentAttribute < 0) {
			return null;
		}
		// Back up to the opening '<' of that tag so the fragment's own <div is counted.
		int start = stripped.lastIndexOf('<', contentAttribute);

		// Scan on from the ATTRIBUTE, not from '<' — searching from the tag's own opening angle
		// bracket finds this same attribute again and collapses the region to nothing.
		int nextFragment = stripped.indexOf("layout:fragment=", contentAttribute + 1);
		int end = nextFragment < 0 ? stripped.length() : stripped.lastIndexOf('<', nextFragment);

		return stripped.substring(start, end);
	}

	private int count(Pattern pattern, String text) {

		Matcher matcher = pattern.matcher(text);
		int count = 0;
		while (matcher.find()) {
			count++;
		}
		return count;
	}
}
