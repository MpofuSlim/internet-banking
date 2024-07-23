package zw.co.innbucks.web.banking.service;


import jakarta.servlet.http.HttpServletRequest;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.web.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.web.banking.domain.dto.QueuedActionResponseDto;
import zw.co.innbucks.web.banking.domain.exception.InvalidPasswordResetTokenException;
import zw.co.innbucks.web.banking.domain.model.AuthToken;
import zw.co.innbucks.web.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.web.banking.domain.model.PasswordResetToken;

public interface SecurityService {

	PasswordResetToken validatePasswordResetToken(String token) throws InvalidPasswordResetTokenException;

	String initiatePasswordReset(String email);

	AuthToken initiateMultiFactorAuth(AuthenticatedUser user);

	QueuedActionResponseDto processMultiFactorAuth(ActionApprovalRequest request, HttpServletRequest servletRequest);

	String changePassword(String token, String password) throws InvalidPasswordResetTokenException,
			ValidationException;

}
