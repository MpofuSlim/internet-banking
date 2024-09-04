package zw.co.innbucks.online.banking.service;


import jakarta.servlet.http.HttpServletRequest;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.QueuedActionResponseDto;
import zw.co.innbucks.online.banking.domain.exception.InvalidPasswordResetTokenException;
import zw.co.innbucks.online.banking.domain.model.AuthToken;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.online.banking.domain.model.PasswordResetToken;

public interface SecurityService {

	PasswordResetToken validatePasswordResetToken(String token) throws InvalidPasswordResetTokenException;

	String initiatePasswordReset(String email);

	AuthToken initiateMultiFactorAuth(AuthenticatedUser user);

	QueuedActionResponseDto processMultiFactorAuth(ActionApprovalRequest request, HttpServletRequest servletRequest);

	String changePassword(String token, String password) throws InvalidPasswordResetTokenException,
			ValidationException;

}
