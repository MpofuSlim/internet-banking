package zw.co.innbucks.online.banking.util;

public final class MsisdnUtil {

	private MsisdnUtil() {}

	/**
	 * Normalizes local format (07x) to international (2637x).
	 * Accepts: 071..., 077..., 078..., 26371..., 26377..., 26378...
	 */
	public static String normalize(String msisdn) {
		if (msisdn == null) return null;
		msisdn = msisdn.trim();
		if (msisdn.startsWith("0")) {
			return "263" + msisdn.substring(1);
		}
		return msisdn;
	}

	/**
	 * Detects provider from normalized MSISDN (must start with 263).
	 * Returns "ECONET" or "NETONE", or null if unrecognized.
	 */
	public static String resolveProvider(String normalizedMsisdn) {
		if (normalizedMsisdn == null) return null;
		if (normalizedMsisdn.startsWith("26377") || normalizedMsisdn.startsWith("26378")) {
			return "Econet";
		}
		if (normalizedMsisdn.startsWith("26371")) {
			return "NetOne";
		}
		return null;
	}

	/**
	 * Validates that the MSISDN is a supported number with a recognized provider.
	 */
	public static boolean isValid(String normalizedMsisdn) {
		return normalizedMsisdn != null
				&& normalizedMsisdn.matches("\\d+")
				&& resolveProvider(normalizedMsisdn) != null
				&& normalizedMsisdn.length() == 12;
	}
}
