package zw.co.innbucks.online.banking.template;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards every template against calling the held-payment predicates.
 * <p>
 * WHY THIS EXISTS. {@code WalletLegOutcome.isHeld}, {@code UtilityPaymentOutcome.isHeld} and
 * {@code HeldWalletState.of} take the {@code Transaction} ENTITY. Pages are handed the mapped DTO, so a
 * {@code T(...).isHeld(transaction)} in a template finds no matching method and the WHOLE page fails to
 * render — for every transaction, not only a held one. Nothing in the build renders a template, so the
 * mistake compiles, passes every test and takes the transaction detail pages down on deploy.
 * <p>
 * A page that needs to know spells the condition on its own model (status, type, response code).
 */
class TemplateHeldPredicateTest {

	private static final Path TEMPLATE_ROOT = Path.of("src/main/resources/templates");

	private static final Pattern ENTITY_PREDICATE_CALL = Pattern.compile(
			"T\\(\\s*zw\\.co\\.innbucks\\.online\\.banking\\.util\\."
					+ "(WalletLegOutcome|UtilityPaymentOutcome|HeldWalletState)\\s*\\)");

	@Test
	void noTemplateCallsAnEntityOnlyHeldPredicate() throws IOException {

		List<String> offenders = new ArrayList<>();

		try (Stream<Path> files = Files.walk(TEMPLATE_ROOT)) {
			for (Path template : files.filter(f -> f.toString().endsWith(".html")).toList()) {
				if (ENTITY_PREDICATE_CALL.matcher(Files.readString(template)).find()) {
					offenders.add(TEMPLATE_ROOT.relativize(template).toString());
				}
			}
		}

		assertThat(offenders)
				.as("""
						These helpers take the Transaction entity; a page holds the DTO, so the call cannot \
						resolve and the page fails to render. Spell the condition on the page's own model.""")
				.isEmpty();
	}
}
