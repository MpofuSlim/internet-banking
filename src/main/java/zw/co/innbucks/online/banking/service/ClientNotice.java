package zw.co.innbucks.online.banking.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * One email telling a client what the bank changed on their online banking profile.
 *
 * <p>Built from the record as it stood BEFORE the change was applied, because some changes (a
 * deletion, an account removed, an email replaced) leave nothing to read afterwards. It is sent
 * only once the change has committed, so nobody is told about a change that was rolled back.
 *
 * @param recipients the addresses to tell, each sent its own copy. Blanks, addresses without an
 *                   {@code @} and repeats (ignoring case) are dropped, so a caller can pass an old
 *                   and a new address without checking whether they differ.
 * @param name       who the greeting addresses: a person's first name or a profile's name
 * @param headline   what happened, in one or two plain sentences
 * @param details    labelled facts listed under the headline, in order
 */
public record ClientNotice(List<String> recipients, String name, String headline, Map<String, String> details) {

	public ClientNotice {

		var kept = new ArrayList<String>();
		var seen = new ArrayList<String>();
		for (var address : recipients == null ? List.<String>of() : recipients) {
			if (address == null || address.isBlank() || !address.contains("@")) {
				continue;
			}
			var trimmed = address.trim();
			var key = trimmed.toLowerCase(Locale.ROOT);
			if (!seen.contains(key)) {
				seen.add(key);
				kept.add(trimmed);
			}
		}
		recipients = List.copyOf(kept);
		details = details == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(details));
	}

	/** A notice with no details yet; add them with {@link #with}. */
	public static ClientNotice to(String name, String headline, String... recipients) {

		return new ClientNotice(recipients == null ? List.of() : Arrays.asList(recipients), name, headline, Map.of());
	}

	/** This notice with one more labelled fact. A null value is left out rather than shown as "null". */
	public ClientNotice with(String label, String value) {

		if (value == null || value.isBlank()) {
			return this;
		}
		var more = new LinkedHashMap<>(details);
		more.put(label, value);
		return new ClientNotice(recipients, name, headline, more);
	}

	/** This notice also sent to another address (a changed email's new one, say). */
	public ClientNotice alsoTo(String recipient) {

		var more = new ArrayList<>(recipients);
		more.add(recipient);
		return new ClientNotice(more, name, headline, details);
	}

	/** "ending 4321": enough for the client to recognise the account without the email carrying it whole. */
	public static String accountEnding(String accountNumber) {

		if (accountNumber == null || accountNumber.isBlank()) {
			return null;
		}
		var trimmed = accountNumber.trim();
		return trimmed.length() <= 4 ? trimmed : "ending " + trimmed.substring(trimmed.length() - 4);
	}

	public boolean hasRecipients() {

		return !recipients.isEmpty();
	}
}
