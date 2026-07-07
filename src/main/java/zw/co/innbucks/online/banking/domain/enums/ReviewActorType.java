package zw.co.innbucks.online.banking.domain.enums;

/**
 * Who performed a review action. resume() is trigger-agnostic — a CLIENT actor when the
 * client responds in-app, BACK_OFFICE when an officer records an offline response.
 */
public enum ReviewActorType {
	BACK_OFFICE,
	CLIENT
}
