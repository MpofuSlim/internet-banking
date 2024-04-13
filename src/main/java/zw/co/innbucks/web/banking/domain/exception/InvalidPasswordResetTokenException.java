package zw.co.innbucks.web.banking.domain.exception;

import org.springframework.security.core.AuthenticationException;

public class InvalidPasswordResetTokenException extends AuthenticationException {

	public InvalidPasswordResetTokenException(String msg) {

		super(msg);
	}
}
