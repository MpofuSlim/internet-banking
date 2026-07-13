package zw.co.innbucks.online.banking.util;

import java.util.Locale;

/**
 * Resolves an ISO 3166-1 alpha-2 country code to its English display name. We persist only the
 * code (the SWIFT/ISO 20022 wire field); the human-readable name is derived for display so there
 * is a single source of truth and no code/name drift.
 */
public final class CountryUtils {

	private CountryUtils() {
	}

	/** "GB" -> "United Kingdom". Returns the input unchanged if it can't be resolved. */
	public static String displayName(String isoCode) {
		if (isoCode == null || isoCode.isBlank()) {
			return isoCode;
		}
		String name = new Locale("", isoCode.trim().toUpperCase()).getDisplayCountry(Locale.ENGLISH);
		return (name == null || name.isBlank() || name.equalsIgnoreCase(isoCode)) ? isoCode : name;
	}
}
