package zw.co.innbucks.online.banking.domain.dto;

import java.util.List;

/**
 * The resolved To and Cc addresses for one {@link zw.co.innbucks.online.banking.domain.enums.RecipientList}.
 * Both lists are never null; an empty To list means nobody is configured and the caller should log and skip.
 */
public record NotificationRecipients(List<String> to, List<String> cc) {

	public static final NotificationRecipients NONE = new NotificationRecipients(List.of(), List.of());

	public NotificationRecipients {
		to = to == null ? List.of() : List.copyOf(to);
		cc = cc == null ? List.of() : List.copyOf(cc);
	}

	public String[] toArray() {
		return to.toArray(String[]::new);
	}

	public String[] ccArray() {
		return cc.toArray(String[]::new);
	}

	public boolean hasTo() {
		return !to.isEmpty();
	}
}
