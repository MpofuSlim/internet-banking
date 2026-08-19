package zw.co.innbucks.online.banking.config;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.BeanProperty;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.Module;
import com.fasterxml.jackson.databind.deser.ContextualDeserializer;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.fasterxml.jackson.databind.deser.std.StringDeserializer;
import com.fasterxml.jackson.databind.module.SimpleModule;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Sanitizes every String arriving in a JSON request body. Values pasted from emails, WhatsApp and
 * spreadsheets carry characters the eye cannot see — a leading space, a non-breaking space, a
 * zero-width mark — which survive all the way to a receiving bank and only fail THERE, after the
 * transfer has been approved ("Invalid account at FBC" on a beneficiary account of " 4827…").
 * Cleaning at the deserialization boundary fixes every current and future JSON entry point at once
 * (transfers, beneficiaries, standing orders, service requests, …) instead of per-field patches.
 *
 * <p>Password fields are deliberately left byte-exact: login is a form post the sanitizer never
 * sees, so trimming a password on the JSON change/reset path — but not at login — would strand the
 * user with a password that never matches (and the account lock is permanent).
 *
 * <p>Deliberately NOT core's {@code Util.sanitizeString}: that one is CSV-tuned — it flattens
 * newlines/tabs to spaces, collapses interior space runs and nulls out blanks, all wrong for JSON
 * free text (multi-line reasons, messages). It also misses NBSP entirely ({@code String.strip()}
 * excludes non-breaking spaces). This sanitizer preserves interior formatting and only removes
 * what no field can legitimately contain.
 */
@Configuration
public class JacksonConfig {

	@Bean
	public Module jsonInputSanitizerModule() {
		var module = new SimpleModule("json-input-sanitizer");
		module.addDeserializer(String.class, new SanitizingStringDeserializer());
		return module;
	}

	static class SanitizingStringDeserializer extends StdDeserializer<String>
			implements ContextualDeserializer {

		// Zero-width, bidi-control, BOM and soft-hyphen characters render as nothing and mean
		// nothing in any field this app accepts — removed wherever they appear in the value.
		private static final Pattern INVISIBLE_CHARS =
				Pattern.compile("[\\u00AD\\u200B-\\u200F\\u202A-\\u202E\\u2060-\\u2064\\uFEFF]");

		// Unicode space variants (NBSP, en/em spaces, narrow NBSP, ideographic space) — folded to a
		// plain space so legitimate interior spacing (names, narrations) survives before the edges
		// are stripped.
		private static final Pattern EXOTIC_SPACES =
				Pattern.compile("[\\u00A0\\u1680\\u2000-\\u200A\\u202F\\u205F\\u3000]");

		SanitizingStringDeserializer() {
			super(String.class);
		}

		@Override
		public JsonDeserializer<?> createContextual(DeserializationContext ctxt, BeanProperty property) {
			if (property != null && property.getName() != null
					&& property.getName().toLowerCase(Locale.ROOT).contains("password")) {
				return StringDeserializer.instance;
			}
			return this;
		}

		@Override
		public String deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
			return sanitize(StringDeserializer.instance.deserialize(p, ctxt));
		}

		static String sanitize(String value) {
			if (value == null || value.isEmpty()) {
				return value;
			}
			var cleaned = INVISIBLE_CHARS.matcher(value).replaceAll("");
			cleaned = EXOTIC_SPACES.matcher(cleaned).replaceAll(" ");
			return cleaned.strip();
		}
	}
}
