package zw.co.innbucks.online.banking.domain.enums;

/**
 * Where a client's ZIMRA registration request rests. Its own enum rather than {@link TranStatus}: the only
 * state that can still be confirmed is INITIATED, and COMPLETED / FAILED describe what ZIMRA answered
 * AFTER the confirmation, which a transaction status cannot say.
 */
public enum ZimraRegistrationStatus {
	/** Captured and awaiting the initiator's confirmation (the OTP step, or the immediate confirm without 2FA). */
	INITIATED,
	/** ZIMRA accepted the TIN and account set; the participant and its accounts now reflect it. */
	COMPLETED,
	/** ZIMRA declined it, gave no definitive answer, or the request never reached the queue. Records untouched. */
	FAILED,
	/** Withdrawn by the initiator, or superseded by a later capture. */
	CANCELLED
}
