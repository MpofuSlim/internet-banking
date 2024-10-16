package zw.co.innbucks.online.banking.util;

import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.util.CollectionUtils;
import zw.co.innbucks.core.dto.messenger.NotificationDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.model.AuthToken;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.Transaction;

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

		var messageBuilder = new StringBuilder();
		messageBuilder.append("<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;" +
				"padding-top:20px;");
		messageBuilder.append("font-family:Verdana'>");
		messageBuilder.append(String.format("Hello %s,<br/><br/>", WebUtil.getUserFullName()));
		messageBuilder.append(String.format("To authorize your %s, please use the following code:",
				action.name().toLowerCase()));
		messageBuilder.append(String.format("<h4>Passcode: %s</h4>", token));
		messageBuilder.append(String.format("<h4>Reference: %s</h4>", tokenReference));
		messageBuilder.append("<h4>This code will expire in 10 minutes</h4>" +
				"<p>For your security, please do not share this code with anyone. <br/>InnBucks will never call, " +
				"email or text you asking for this passcode.</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>");

		return messageBuilder.toString();
	}

	public static String getAuthEmailNotification(String token, String tokenReference) {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;padding-top:20px;" +
				"font-family:Verdana'>" +
				String.format("Hello %s,<br/><br/>", WebUtil.getUserFullName()) +
				"To verify your identity, please use the following code:" +
				String.format("<h4>Passcode: %s</h4>", token) +
				String.format("<h4>Reference: %s</h4>", tokenReference) +
				"<h4>This code will expire in 10 minutes</h4>" +
				"<p>For your security, please do not share this code with anyone. <br/>InnBucks will never call, " +
				"email or text you asking for this passcode.</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	public static String getTranApprovalRequiredEmailNotification(Transaction transaction, String clientName) {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;padding-top:20px;" +
				"font-family:Verdana'>Good day,<br/><br/>" +
				"A transaction has been initiated and requires your approval. Please review the details below:" +
				String.format("<h4>Amount: %s</h4>", WebUtil.formatAmount(transaction.getAmount(),
						String.valueOf(transaction.getCurrency()))) +
				String.format("<h4>Narration: %s</h4>", transaction.getNarration()) +
				String.format("<h4>Initiated By: %s</h4>", transaction.getInitiatorName()) +
				String.format("<p>To verify and approve this transaction, please login to your Online Banking (%s) " +
						"profile.<br/><br/>", clientName) +
				"For your security, do not share your login credentials or any verification codes with " +
				"anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	public static String getTranRejectedEmailNotification(Transaction transaction) {

		var emailBuilder = new StringBuilder("<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;" +
				"width:75%;padding-top:20px;font-family:Verdana'>" +
				String.format("Hi %s ,<br/><br/>", transaction.getInitiatorName()) +
				"We regret to inform you that the following transaction you initiated has been rejected:" +
				String.format("<h4>Amount: %s</h4>", WebUtil.formatAmount(transaction.getAmount(),
						String.valueOf(transaction.getCurrency()))) +
				String.format("<h4>Narration: %s</h4>", transaction.getNarration()));

		if (!CollectionUtils.isEmpty(transaction.getRejectedBy())) {
			emailBuilder.append(String.format("<h4>Rejected By: %s</h4>", transaction.getRejectedBy().get(0)));
		}

		emailBuilder.append(String.format("<h4>Reason for Rejection: %s</h4>", transaction.getRejectedReason()));
		emailBuilder.append("For your security, do not share your login credentials or any verification codes with " +
				"anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>");

		return emailBuilder.toString();
	}

	public static String getTranEmailNotification() {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;padding-top:20px;" +
				"font-family:Verdana'>" +
				String.format("Hello %s,<br/><br/>", WebUtil.getUserFullName()) +
				"<p>Thank you for your payment. <br/>Please find the payment confirmation details attached.</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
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
