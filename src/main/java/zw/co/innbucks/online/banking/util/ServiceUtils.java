package zw.co.innbucks.online.banking.util;

import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import zw.co.innbucks.core.dto.messenger.NotificationDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.model.AuthToken;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
public class ServiceUtils {

	private ServiceUtils() {

	}

	public static List<SimpleGrantedAuthority> getAuthorities(Set<Permission> permissions) {

		var permissionList = permissions.stream().map(p -> p.getName().name()).collect(Collectors.toList());
		return getGrantedAuthorities(permissionList);
	}

	private static List<SimpleGrantedAuthority> getGrantedAuthorities(List<String> permissions) {

		List<SimpleGrantedAuthority> authorities = new ArrayList<>();
		for (String permission : permissions) {
			authorities.add(new SimpleGrantedAuthority(permission));
		}
		return authorities;
	}

	@SneakyThrows
	public static NotificationDto getActionTokenNotification(QueuedAction queuedAction, AuthToken actionAuthToken) {

		StringBuilder sb;

		switch (queuedAction.getAction()) {
			case TRANSACTION:
				sb = new StringBuilder("Pin reset requested via InnBucks Agent, please use the below " +
						"details to verify this action.");
				break;
			default:
				throw new ValidationException("Invalid queued action received");
		}

		sb.append("\nOTP: " + actionAuthToken.getClearToken());
		sb.append("\nReference: " + actionAuthToken.getReference());
		sb.append("\nDo not share this OTP");

		return NotificationDto.builder()
				.message(sb.toString())
				//.destination(queuedAction.getMsisdn())
				.build();
	}

	public static String getOtpEmailNotification(Action action, String token, String tokenReference) {

		StringBuilder messageBuilder = new StringBuilder(
				String.format("Please use the below verification details to authorize your %s%n%n",
						action.name().toLowerCase()));
		messageBuilder.append(String.format("OTP: %s%n", token));
		messageBuilder.append(String.format("Reference: %s%n%n", tokenReference));
		messageBuilder.append(String.format("Please keep this OTP private and do not share it with anyone.%n"));
		messageBuilder.append(String.format("If you requested it by mistake, you can disregard this message.%n"));
		messageBuilder.append("If this was not you, please contact us and change your password immediately.");

		return messageBuilder.toString();
	}

	public static String getAuthEmailNotification(String token, String tokenReference) {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;padding-top:20px;" +
				"font-family:Verdana'>" +
				String.format("Hello, %s<br/><br/>", WebUtil.getUserFullName()) +
				"To verify your identity, please use the following code:" +
				String.format("<h4>Passcode: %s</h4>", token) +
				String.format("<h4>Reference: %s</h4>", tokenReference) +
				"<h4>Expiration: This code will expire in 10 minutes</h4>" +
				"<p>For your security, please do not share this code with anyone. <br/>InnBucks will never call, " +
				"email or text you asking for this passcode.</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	public static String getTranEmailNotification() {

		StringBuilder messageBuilder = new StringBuilder(String.format("Dear Customer, %n%n"));
		messageBuilder.append(String.format("Thank you for your payment.%n"));
		messageBuilder.append(String.format("Please find the payment confirmation details attached.%n%n"));
		messageBuilder.append(String.format("Best regards,%n"));
		messageBuilder.append("InnBucks MicroBank");
		return messageBuilder.toString();
	}

	@SneakyThrows
	public static void validateResendAttempts(int currentAttempts, int maxAttempts, String userId) {

		if (currentAttempts >= maxAttempts) {
			//todo change this message
			String errorMessage = String.format("Too many token resend attempts for userId %s", userId);
			log.warn(errorMessage);
			throw new ValidationException(String.format("%s, please contact support", errorMessage));
		}
	}

	public static String generateToken() {
		SecureRandom secureRandom = new SecureRandom();
		byte[] tokenBytes = new byte[48]; // 48 bytes for a stronger token (384  bits)
		secureRandom.nextBytes(tokenBytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);
	}
}
