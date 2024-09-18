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

import static zw.co.innbucks.online.banking.util.WebUtil.getClientIpAddress;
import static zw.co.innbucks.online.banking.util.WebUtil.getDeviceDetails;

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

	public static String getAuthEmailNotification(String token, String tokenReference, String location) {

		return "We noticed a login attempt on your account from the following details: <br><br>" +
				String.format("<b>IP Address:</b> %s<br>", getClientIpAddress()) +
				String.format("<b>Location:</b> %s<br>", location) +
				String.format("<b>Device Information:</b> %s<br><br>", getDeviceDetails()) +
				"To complete the login, please use the following details: <br><br>" +
				String.format("<b>Reference:</b> %s<br>", tokenReference) +
				String.format("<b>Verification Code:</b> %s<br><br>", token) +
				"If you did not initiate this login attempt or do not recognize this information, please contact our" +
				" customer service immediately on +263569.<br><br>";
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
