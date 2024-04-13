package zw.co.innbucks.web.banking.service;


import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.web.banking.domain.exception.InvalidPasswordResetTokenException;
import zw.co.innbucks.web.banking.domain.model.PasswordResetToken;

public interface SecurityService {

	PasswordResetToken validatePasswordResetToken(String token) throws InvalidPasswordResetTokenException;

	String initiatePasswordReset(String email);

	String changePassword(String token, String password) throws InvalidPasswordResetTokenException, ValidationException;

}
