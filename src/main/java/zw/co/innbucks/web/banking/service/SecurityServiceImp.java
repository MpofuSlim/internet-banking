package zw.co.innbucks.web.banking.service;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.web.banking.domain.exception.InvalidPasswordResetTokenException;
import zw.co.innbucks.web.banking.domain.model.PasswordResetToken;
import zw.co.innbucks.web.banking.domain.model.User;
import zw.co.innbucks.web.banking.repository.PasswordResetTokenRepository;

import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class SecurityServiceImp implements SecurityService {

	final   UserService                  userService;
	final   NotificationService          notificationService;
	final   PasswordResetTokenRepository resetTokenRepository;
	@Value("${console.security.password.resetTokenExpiry:60}")
	private long                         passwordResetTokenExpiry;
	@Value("${console.app.name:InnBucks Web Banking}")
	private String                       appName;
	@Value("${console.app.baseUrl:http://localhost:8080/}")
	private String                       appBaseUrl;

	@Override
	public PasswordResetToken validatePasswordResetToken(String token) throws InvalidPasswordResetTokenException {

		PasswordResetToken passwordResetToken =
				resetTokenRepository.findFirstByTokenAndExpiryDateIsGreaterThanEqual(token, LocalDateTime.now());

		if (Objects.isNull(passwordResetToken)) {
			throw new InvalidPasswordResetTokenException("Invalid password reset token");
		}

		return passwordResetToken;

	}

	public String initiatePasswordReset(String email) {

		String response = "An email will be sent to this email address if an account is registered under it";

		Optional<User> optionalUser = userService.getUserByEmail(email);

		if (!optionalUser.isPresent()) {
			log.warn(String.format("Un registered email address: %s has been used to initiate a password reset",
					email));
			return response;
		}

		User user = optionalUser.get();

		PasswordResetToken passwordResetToken = PasswordResetToken.builder()
				.userId(user.getId())
				.token(UUID.randomUUID().toString())
				.expiryDate(LocalDateTime.now().plusMinutes(passwordResetTokenExpiry))
				.build();

		resetTokenRepository.saveAndFlush(passwordResetToken);
		StringBuilder messageBuilder = new StringBuilder(
				String.format("Someone has requested a password reset for the following account: %n%n"));
		messageBuilder.append(String.format("Site Name: %s %n%n", appName));
		messageBuilder.append(String.format("Username: %s %n%n", user.getCredential().getUsername()));
		messageBuilder.append(String.format("Click the link below to reset you password: %n"));
		messageBuilder.append(String.format("%s%s%s %n%n", appBaseUrl, "auth/change-password/",
				passwordResetToken.getToken()));
		messageBuilder.append("If this was a mistake, just ignore this email and nothing will happen");
		notificationService.sendEmail(new String[]{user.getEmail()}, "Password Reset", messageBuilder.toString(), false);

		return response;
	}

	@Override
	public String changePassword(String token, String password) throws InvalidPasswordResetTokenException,
			ValidationException {

		PasswordResetToken passwordResetToken = validatePasswordResetToken(token);
		userService.changeUserPassword(passwordResetToken.getUserId(), password);
		deleteToken(passwordResetToken.getId());
		return "Request processed successfully";
	}

	@Async
	public void deleteToken(String tokenId) {

		resetTokenRepository.deleteById(tokenId);
	}
}
