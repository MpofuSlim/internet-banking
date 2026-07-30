package zw.co.innbucks.online.banking.template;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Nested;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards every template against printing a currency code and a dollar sign side by side.
 * <p>
 * WHY THIS EXISTS. {@code WebUtil.formatAmount(amount, currency)} prints {@code "USD 1,234.00"} when
 * it is given a currency and falls back to {@code "$1,234.00"} when the currency is blank. Pages that
 * printed the code themselves and then called {@code formatAmount(amount, '')} therefore rendered
 * <strong>{@code USD $1,234.00}</strong> — a dollar sign glued to whatever currency the payment was
 * actually in, so a ZWG or GBP amount read as dollars.
 * <p>
 * It is a display-only defect, which is exactly why it survives: nothing fails, and the page looks
 * plausible until someone reads the amount carefully. It was fixed once on the client transaction
 * page and then quietly persisted on nine other pages for months, because there was nothing to stop
 * the next page from being copied from an unfixed sibling.
 * <p>
 * Every live call site now passes a real currency, so the rule is absolute: no whitelist.
 */
class TemplateAmountFormattingTest {

	private static final Path TEMPLATE_ROOT = Path.of("src/main/resources/templates");

	/** {@code formatAmount(<anything>, '')} — the blank-currency form, across line breaks. */
	private static final Pattern BLANK_CURRENCY =
			Pattern.compile("formatAmount\\s*\\([^)]*,\\s*(''|\"\")\\s*\\)");

	@Test
	void noTemplateFormatsAnAmountWithoutItsCurrency() throws IOException {

		List<String> offenders = new ArrayList<>();

		try (Stream<Path> files = Files.walk(TEMPLATE_ROOT)) {
			for (Path template : files.filter(f -> f.toString().endsWith(".html")).toList()) {
				if (BLANK_CURRENCY.matcher(Files.readString(template)).find()) {
					offenders.add(TEMPLATE_ROOT.relativize(template).toString());
				}
			}
		}

		assertThat(offenders)
				.as("""
						formatAmount(amount, '') falls back to a '$' prefix. Pages that also print the \
						currency code render "USD $1,234.00", and a non-dollar amount reads as dollars. \
						Pass the currency instead: formatAmount(amount, x.currency).""")
				.isEmpty();
	}

	@Nested
	class Detector {

		@Test
		void catchesTheSingleLineForm() {
			assertThat(BLANK_CURRENCY.matcher(
					"${T(...WebUtil).formatAmount(standingOrder.amount, '')}").find()).isTrue();
		}

		@Test
		void catchesTheFormWrappedAcrossLines() {
			assertThat(BLANK_CURRENCY.matcher("""
					${batch.currency +  ' ' +
					T(...WebUtil).formatAmount(batch.totalAmount, '')
					+ ' (' + batch.totalEntries + ')' }""").find()).isTrue();
		}

		@Test
		void allowsACurrencyBearingCall() {
			assertThat(BLANK_CURRENCY.matcher(
					"${T(...WebUtil).formatAmount(transaction.amount, transaction.currency)}").find()).isFalse();
		}
	}
}
