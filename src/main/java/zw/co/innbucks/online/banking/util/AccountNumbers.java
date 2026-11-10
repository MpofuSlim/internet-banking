package zw.co.innbucks.online.banking.util;

import org.springframework.util.StringUtils;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The one rule for what an account identifier typed or uploaded into the app may look like.
 * <p>
 * A spreadsheet is the commonest source of account numbers, and a spreadsheet that has decided a
 * column is numeric rewrites what it holds: a Nedbank account became {@code 11992257670.00} and a
 * Stanbic one {@code 9.14E+12} on their way through Excel. Nothing between the upload and the rails
 * ever looked at the value, so the client was debited and the receiving bank rejected the credit
 * days later. Every entry point (batch rows, the transfer form, the beneficiary form) runs the value
 * through here so the person who can fix the file is told at once, before anything is approved or
 * debited.
 */
public final class AccountNumbers {

	/**
	 * Where the value came from — it decides the remedy a refusal names. A file's fix is in the
	 * spreadsheet ("format the column as Text"); telling someone who typed into a form to re-save a
	 * file they never uploaded sends them looking for one.
	 */
	public enum Source {
		FILE, FORM
	}

	// Every whitespace character (ASCII or Unicode separator) plus invisible format characters
	// (zero-width marks, BOM) — nothing an account identifier may legitimately contain.
	private static final Pattern NOISE = Pattern.compile("[\\s\\p{Z}\\p{Cf}]");

	// What a spreadsheet's "Number, 2 decimals" format appends to a whole number ("11992257670.00").
	// The digits before the point are intact, so this is repaired, not refused — refusing it only
	// sends the client back to Excel for a fix the app can make itself. Leading text markers ("'",
	// "`") that Excel and its imitators prefix to a cell forced to text are repaired the same way.
	private static final Pattern ZERO_DECIMALS = Pattern.compile("\\.0+$");
	private static final Pattern TEXT_MARKER = Pattern.compile("^['`]+");

	// A number the way a spreadsheet writes one when the digits are NOT all there: real decimals
	// ("287.5" — an amount in the account column) or scientific notation ("9.14E+12", "3.E+12"), which
	// has already thrown digits away. Nothing can be repaired here, only refused with the cause named.
	private static final Pattern SPREADSHEET_NUMBER =
			Pattern.compile("^\\d+\\.\\d*([eE][+-]?\\d+)?$|^\\d+[eE][+-]?\\d+$");

	// Letters and digits (bank accounts, IBANs, wallet numbers), an optional leading '+' (an msisdn
	// in international form), and '-' (some banks print their accounts in dashed groups and those
	// have been accepted on the rails). Anything else — a '.', a quote, a colon, a text marker — is
	// never part of an account.
	private static final Pattern ACCEPTED = Pattern.compile("^\\+?[A-Za-z0-9-]+$");

	// Every account on every rail carries at least one digit. A value with none is a name that has
	// landed in the account column (the file's columns are shifted) — and once normalize has removed
	// the space from "Rollett Bradley" it would otherwise pass as an alphanumeric account.
	private static final Pattern ANY_DIGIT = Pattern.compile("\\d");

	private static final int MAX_VALUE_PREVIEW = 40;

	private AccountNumbers() {
	}

	/**
	 * Whether the number is a general-ledger account rather than a customer account. Core banking
	 * (bankers-realm-integration) decides this by length alone, exactly six characters, and this mirrors
	 * it: a GL has no branch of its own, so the branch must travel with the posting.
	 */
	public static boolean isGeneralLedger(String account) {

		return account != null && account.trim().length() == GENERAL_LEDGER_LENGTH;
	}

	private static final int GENERAL_LEDGER_LENGTH = 6;

	/**
	 * The value with every repair a spreadsheet's damage allows: visible and invisible spacing removed
	 * (NBSP and zero-width characters included — the receiving bank only rejects those after approval),
	 * a leading text marker dropped, and a trailing ".00" cut off a whole number. The result is what the
	 * approver sees and what the rails receive, so nothing is altered after approval. Null and blank
	 * pass through unchanged.
	 */
	public static String normalize(String account) {

		if (!StringUtils.hasText(account)) {
			return account;
		}
		var cleaned = NOISE.matcher(account).replaceAll("");
		cleaned = TEXT_MARKER.matcher(cleaned).replaceFirst("");
		return ZERO_DECIMALS.matcher(cleaned).replaceFirst("");
	}

	/**
	 * Why the value cannot be an account identifier, worded for the person who entered it and ending
	 * with what they can do about it, or empty when it can. Blank is not judged here — whether the
	 * field is required belongs to the caller. Callers pass the value through {@link #normalize}
	 * first; what that repairs is never refused.
	 */
	public static Optional<String> defect(String account, Source source) {

		if (!StringUtils.hasText(account)) {
			return Optional.empty();
		}
		// Short enough to read before a toast auto-hides, and each names the fix, not just the fault.
		if (SPREADSHEET_NUMBER.matcher(account).matches()) {
			return Optional.of(String.format(
					"'%s' is a spreadsheet number, not an account number, and its digits are lost. %s",
					preview(account),
					source == Source.FILE
							? "Format the account column as Text, enter the account again and save the file."
							: "Enter the full account number."));
		}
		if (!ACCEPTED.matcher(account).matches()) {
			return Optional.of(String.format(
					"'%s' contains characters that cannot be part of an account number. %s",
					preview(account),
					source == Source.FILE
							? "Correct it in the file and upload the file again."
							: "Enter the account number again."));
		}
		if (!ANY_DIGIT.matcher(account).find()) {
			return Optional.of(String.format(
					"'%s' has no digits, so it cannot be an account number. %s",
					preview(account),
					source == Source.FILE
							? "Check that the file's columns are in the template's order."
							: "Enter the account number again."));
		}
		return Optional.empty();
	}

	private static String preview(String value) {
		return value.length() <= MAX_VALUE_PREVIEW ? value : value.substring(0, MAX_VALUE_PREVIEW) + "...";
	}
}
