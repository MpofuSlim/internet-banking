package zw.co.innbucks.online.banking.domain.enums;

/**
 * Audience of a review event. The client's details page renders CLIENT_VISIBLE events
 * only; the back-office timeline shows everything.
 */
public enum ReviewVisibility {
	INTERNAL,
	CLIENT_VISIBLE
}
