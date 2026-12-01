package zw.co.innbucks.online.banking.security;

import org.springframework.security.authentication.BadCredentialsException;

/**
 * A customer gave the right password to a staff-only deployment (StaffOnlyGate).
 *
 * <p>A BadCredentialsException on purpose: the sign-in page words every one of those the same way, so the person
 * signing in is told exactly what a wrong password is told, and learns nothing about the account. The message
 * is for the audit trail's LOGIN_FAILED record, which only staff read.
 *
 * <p>It is the one failed sign-in that is NOT counted towards a lockout (AuthenticationEventListener): the password
 * was right, and a lock taken here would lock the customer out of every deployment that shares this database.
 */
public class StaffOnlyRefusal extends BadCredentialsException {

	public StaffOnlyRefusal() {
		super("A customer tried to sign in to the staff-only portal");
	}
}
