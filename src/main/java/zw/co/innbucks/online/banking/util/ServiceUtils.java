package zw.co.innbucks.online.banking.util;

import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang.WordUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.util.CollectionUtils;
import org.springframework.web.util.HtmlUtils;
import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.core.dto.messenger.NotificationDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.util.TransactionUtil;
import zw.co.innbucks.core.util.Util;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.BeneficiaryType;
import zw.co.innbucks.online.banking.domain.enums.DebitMode;
import zw.co.innbucks.online.banking.domain.enums.SafType;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.NotificationReviewReasonCode;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeChangeRequestStatus;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;
import zw.co.innbucks.online.banking.domain.model.StpMessageActionRequest;
import zw.co.innbucks.online.banking.domain.model.Batch;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.domain.model.Role;
import zw.co.innbucks.online.banking.domain.model.Beneficiary;
import zw.co.innbucks.online.banking.domain.model.StandingOrder;
import zw.co.innbucks.online.banking.domain.model.SafTransaction;
import zw.co.innbucks.online.banking.domain.model.ServiceRequest;
import zw.co.innbucks.online.banking.domain.model.ServiceRequestBatch;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.domain.model.User;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static zw.co.innbucks.core.util.TransactionUtil.isWalletAccount;
import static zw.co.innbucks.core.util.Util.generateShortReference;
import static zw.co.innbucks.online.banking.domain.enums.ExtendedType.INTERNAL;
import static zw.co.innbucks.online.banking.domain.enums.ExtendedType.RTGS;
import static zw.co.innbucks.online.banking.util.WebUtil.getDisplayText;

@Slf4j
public class ServiceUtils {

	private ServiceUtils() {

	}

	public static String escapeLikeWildcards(String input) {
		if (input == null) return "";
		return input.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
	}

	// Friendly display label for a User — full name when available, falls back to email,
	// finally the raw id. Used wherever the user is shown to operations staff (audit logs,
	// tier configuration, etc.) so the fallback rules stay consistent.
	public static String displayName(User u) {
		if (u == null) return "?";
		String first = u.getFirstName() == null ? "" : u.getFirstName();
		String last = u.getLastName() == null ? "" : u.getLastName();
		String name = (first + " " + last).trim();
		if (!name.isEmpty()) return name;
		return u.getEmail() == null ? u.getId() : u.getEmail();
	}

	public static List<SimpleGrantedAuthority> getAuthorities(Set<Permission> permissions) {

		return getAuthorities(permissions, null);
	}

	/**
	 * A user's full authority set: direct permissions (client model) unioned
	 * with the permissions of every assigned role (back office model). The set
	 * dedupes overlap when several roles grant the same permission.
	 */
	public static List<SimpleGrantedAuthority> getAuthorities(Set<Permission> permissions, Set<Role> roles) {

		var names = new LinkedHashSet<String>();

		if (!CollectionUtils.isEmpty(permissions)) {
			permissions.forEach(p -> names.add(p.getName().name()));
		}
		if (!CollectionUtils.isEmpty(roles)) {
			roles.forEach(role -> role.getPermissions().forEach(p -> names.add(p.getName().name())));
		}

		return names.stream().map(SimpleGrantedAuthority::new).collect(Collectors.toList());
	}

	/**
	 * What a verification-code message calls the action. The enum name humanised is right for most
	 * ("Transaction", "Batch Payment"); the bank's own ZIMRA tax is named as its screens name it, and an
	 * acronym keeps its capitals in running text ("your ZIMRA registration", never "your zimra ...").
	 * Every other action reads exactly as before.
	 */
	public static String otpActionLabel(Action action) {

		if (Action.BANK_TAX_PAYMENT == action) {
			return "ZIMRA Tax Payment";
		}
		return getDisplayText(String.valueOf(action));
	}

	private static String otpActionPhrase(Action action) {

		if (Action.BANK_TAX_PAYMENT == action) {
			return "ZIMRA tax payment";
		}
		if (Action.ZIMRA_REGISTRATION == action) {
			return "ZIMRA registration";
		}
		return getDisplayText(String.valueOf(action)).toLowerCase();
	}

	public static String getOtpEmailNotification(Action action, String token, String tokenReference) {

		var messageBuilder = new StringBuilder();
		messageBuilder.append("<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;" +
				"padding-top:20px;");
		messageBuilder.append("font-family:Verdana'>");
		messageBuilder.append(String.format("Hello %s,<br/><br/>", WebUtil.getUserFullName()));
		messageBuilder.append(String.format("To authorize your %s, please use the following code:",
				otpActionPhrase(action)));
		messageBuilder.append(String.format("<h4>Passcode: %s</h4>", token));
		messageBuilder.append(String.format("<h4>Reference: %s</h4>", tokenReference));
		messageBuilder.append("<h4>This code will expire in 10 minutes</h4>" +
				"<p>For your security, please do not share this code with anyone. <br/>InnBucks will never call, " +
				"email or text you asking for this passcode.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>");

		return messageBuilder.toString();
	}

	public static NotificationDto getOtpSmsNotification(Action action, String token, String tokenReference,
	                                                    String destination) {

		String messageBuilder = String.format("Hello %s, to verify your %s, please use the passcode %s (reference %s). This code will expire in 10 minutes",
				WebUtil.getFirstName(),otpActionPhrase(action),token,tokenReference);

		return NotificationDto.builder()
				.message(messageBuilder)
				.destination(destination)
				.build();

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
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	public static NotificationDto getAuthSmsNotification(String token, String tokenReference,
	                                                     String destination) {

		String message = String.format("Hello %s, to verify your identity, please use the passcode %s (reference %s). This code will expire in 10 minutes",
				WebUtil.getFirstName(),token,tokenReference);

		return NotificationDto.builder()
				.message(message)
				.destination(destination)
				.build();
	}

	public static String getTranApprovalRequiredEmailNotification(Transaction transaction, String clientName) {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;padding-top:20px;" +
				"font-family:Verdana'>Good day,<br/><br/>" +
				"A transaction has been initiated and requires your approval. Please review the details below:" +
				String.format("<h4>Amount: %s</h4>", WebUtil.formatAmount(transaction.getAmount(),
						String.valueOf(transaction.getCurrency()))) +
				// Free text (a typed narration, a taxpayer name ZIMRA returned, a person's or company's name):
				// escaped, or the maker plants markup in the email approvers are trained to trust.
				String.format("<h4>Narration: %s</h4>", escapeEmailHtml(transaction.getNarration())) +
				String.format("<h4>Initiated By: %s</h4>", escapeEmailHtml(transaction.getInitiatorName())) +
				String.format("<p>To verify and approve this transaction, please login to your Online Banking (%s) " +
						"profile.<br/><br/>", escapeEmailHtml(clientName)) +
				"For your security, do not share your login credentials or any verification codes with " +
				"anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	public static String getTranRejectedEmailNotification(Transaction transaction) {

		var emailBuilder = new StringBuilder("<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;" +
				"width:75%;padding-top:20px;font-family:Verdana'>" +
				String.format("Hi %s ,<br/><br/>", escapeEmailHtml(transaction.getInitiatorName())) +
				"We regret to inform you that the following transaction you initiated has been rejected:" +
				String.format("<h4>Amount: %s</h4>", WebUtil.formatAmount(transaction.getAmount(),
						String.valueOf(transaction.getCurrency()))) +
				String.format("<h4>Narration: %s</h4>", escapeEmailHtml(transaction.getNarration())));

		if (!CollectionUtils.isEmpty(transaction.getRejectedBy())) {
			emailBuilder.append(String.format("<h4>Rejected By: %s</h4>",
					escapeEmailHtml(transaction.getRejectedBy().get(0))));
		}

		// The checker's own words: the one value here a person types freely into the page.
		emailBuilder.append(String.format("<h4>Reason for Rejection: %s</h4>",
				escapeEmailHtml(transaction.getRejectedReason())));
		emailBuilder.append("For your security, do not share your login credentials or any verification codes with " +
				"anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>");

		return emailBuilder.toString();
	}

	/** Null-safe HTML escape for client-entered free text (names, messages, reasons)
	 *  interpolated into HTML email bodies — raw interpolation is an HTML-injection hole
	 *  into staff and client mailboxes. Public so services that build their own bodies
	 *  (e.g. invoice discounting) share it instead of re-rolling escaping. */
	public static String escapeEmailHtml(String value) {
		return value == null ? "" : HtmlUtils.htmlEscape(value);
	}

	/** Deep link into the app for a notification email. The base URL is per-environment
	 *  ({@code service-config.app-base-url}) — a hardcoded host sends a dev or UAT recipient
	 *  clicking through to PRODUCTION. Tolerates a base URL with or without a trailing slash.
	 *  Public so services that build their own email bodies (e.g. invoice discounting) link the
	 *  same way instead of re-rolling — or hardcoding — the host. */
	public static String appLink(String appBaseUrl, String relativePath) {
		var base = appBaseUrl == null ? "" : appBaseUrl.trim();
		return (base.endsWith("/") ? base : base + "/") + relativePath;
	}

	/** TT Email #1 — International Banking is told a new request awaits processing. */
	public static String getTelegraphicTransferRequestSubmittedEmailNotification(Transaction transaction, String participantName) {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;" +
				"width:75%;padding-top:20px;font-family:Verdana'>" +
				"Hi Team,<br/><br/>" +
				"A new telegraphic transfer request has been submitted and requires processing:" +
				String.format("<h4>Reference: %s</h4>", transaction.getReference()) +
				String.format("<h4>Client: %s</h4>", escapeEmailHtml(participantName)) +
				// Transaction.currency is the currency the amount is denominated in — debit- or
				// beneficiary-side per the client's AmountBasis choice. Never assume the destination
				// currency here: a deduct-from-account amount is in the source account's currency.
				String.format("<h4>Amount: %s %s</h4>", transaction.getCurrency(), transaction.getAmount()) +
				String.format("<h4>Beneficiary: %s</h4>", escapeEmailHtml(transaction.getBeneficiaryName())) +
				String.format("<h4>Beneficiary Bank: %s (%s)</h4>",
						escapeEmailHtml(transaction.getBeneficiaryBankName()), transaction.getBeneficiaryBankSwiftCode()) +
				"<p>Please log in to the back-office portal to review this request.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	/** TT Email #2 — the client's request was approved by International Banking. */
	public static String getTelegraphicTransferApprovedEmailNotification(Transaction transaction) {

		// Amount denominated in Transaction.currency (per the client's AmountBasis choice).
		var currency = String.valueOf(transaction.getCurrency());

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;" +
				"width:75%;padding-top:20px;font-family:Verdana'>" +
				String.format("Hi %s,<br/><br/>", escapeEmailHtml(transaction.getInitiatorName())) +
				"Your telegraphic transfer request has been approved and is being processed:" +
				String.format("<h4>Reference: %s</h4>", transaction.getReference()) +
				String.format("<h4>Amount: %s %s</h4>", currency, transaction.getAmount()) +
				String.format("<h4>Beneficiary: %s</h4>", escapeEmailHtml(transaction.getBeneficiaryName())) +
				"<p>Please allow 2-5 business days for the transfer to complete.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	/** TT Email #6 — the wire has been processed (sent on SWIFT); the SWIFT message is on the portal. */
	public static String getTelegraphicTransferSettledEmailNotification(Transaction transaction) {

		// Amount denominated in Transaction.currency (per the client's AmountBasis choice).
		var currency = String.valueOf(transaction.getCurrency());

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;" +
				"width:75%;padding-top:20px;font-family:Verdana'>" +
				String.format("Hi %s,<br/><br/>", escapeEmailHtml(transaction.getInitiatorName())) +
				"Your telegraphic transfer has been processed and sent by International Banking:" +
				String.format("<h4>Reference: %s</h4>", transaction.getReference()) +
				String.format("<h4>Amount: %s %s</h4>", currency, transaction.getAmount()) +
				String.format("<h4>Beneficiary: %s</h4>", escapeEmailHtml(transaction.getBeneficiaryName())) +
				"<p>The SWIFT confirmation for this transfer is now available on your online banking " +
				"portal under the transaction's supporting documents.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	/** TT Email #3 — the client's request was rejected by International Banking. */
	public static String getTelegraphicTransferRejectedEmailNotification(Transaction transaction, String reason) {

		// Amount denominated in Transaction.currency (per the client's AmountBasis choice).
		var currency = String.valueOf(transaction.getCurrency());

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;" +
				"width:75%;padding-top:20px;font-family:Verdana'>" +
				String.format("Hi %s,<br/><br/>", escapeEmailHtml(transaction.getInitiatorName())) +
				"We regret to inform you that your telegraphic transfer request could not be approved:" +
				String.format("<h4>Reference: %s</h4>", transaction.getReference()) +
				String.format("<h4>Amount: %s %s</h4>", currency, transaction.getAmount()) +
				String.format("<h4>Reason: %s</h4>", escapeEmailHtml(reason)) +
				"<p>Please contact your relationship manager for further assistance.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	/** TT Email #4 — International Banking needs more information from the client. */
	public static String getTelegraphicTransferInfoRequestedEmailNotification(Transaction transaction, String message) {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;" +
				"width:75%;padding-top:20px;font-family:Verdana'>" +
				String.format("Hi %s,<br/><br/>", escapeEmailHtml(transaction.getInitiatorName())) +
				"Additional information has been requested for your telegraphic transfer:" +
				String.format("<h4>Reference: %s</h4>", transaction.getReference()) +
				String.format("<h4>Message from International Banking: %s</h4>", escapeEmailHtml(message)) +
				"<p>Please contact International Banking with the requested information or " +
				"documents, quoting your reference.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	/** TT Email #5 — the client has responded to an information request; International Banking is told. */
	public static String getTelegraphicTransferClientRespondedEmailNotification(Transaction transaction, String message) {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;" +
				"width:75%;padding-top:20px;font-family:Verdana'>" +
				"Hi Team,<br/><br/>" +
				"A client has responded to an information request on their telegraphic transfer:" +
				String.format("<h4>Reference: %s</h4>", transaction.getReference()) +
				String.format("<h4>Client: %s</h4>", escapeEmailHtml(transaction.getInitiatorName())) +
				String.format("<h4>Response: %s</h4>", escapeEmailHtml(message)) +
				"<p>The request has returned to the processing queue. Please log in to review the response " +
				"and any documents provided.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	public static String getTranEmailNotification(String recipientName) {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;padding-top:20px;" +
				"font-family:Verdana'>" +
				String.format("Hello %s,<br/><br/>", recipientName) +
				"<p>Thank you for your payment. <br/>Please find the payment confirmation details attached.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	public static String getServiceRequestRejectedEmailNotification(ServiceRequest request) {

		var emailBuilder = new StringBuilder("<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;" +
				"width:75%;padding-top:20px;font-family:Verdana'>" +
				String.format("Hi %s,<br/><br/>", request.getInitiatorName()) +
				"We regret to inform you that the following service request you initiated has been rejected:");

		emailBuilder.append(String.format("<h4>Type: %s</h4>", getDisplayText(String.valueOf(request.getType()))));

		if (StringUtils.isNotBlank(request.getNarration())) {
			emailBuilder.append(String.format("<h4>Summary: %s</h4>", request.getNarration()));
		}

		if (!CollectionUtils.isEmpty(request.getRejectedBy())) {
			emailBuilder.append(String.format("<h4>Rejected By: %s</h4>", request.getRejectedBy().get(0)));
		}

		if (StringUtils.isNotBlank(request.getRejectedReason())) {
			emailBuilder.append(String.format("<h4>Reason for Rejection: %s</h4>", request.getRejectedReason()));
		}

		emailBuilder.append("<br/><p>For your security, do not share your login credentials or any verification codes with " +
				"anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>");

		return emailBuilder.toString();
	}

	public static String getServiceRequestApprovalRequiredEmailNotification(ServiceRequest request, String clientName) {

		var emailBuilder = new StringBuilder("<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;" +
				"width:75%;padding-top:20px;font-family:Verdana'>Good day,<br/><br/>" +
				"A service request has been initiated and requires your approval. Please review the details below:");

		emailBuilder.append(String.format("<h4>Type: %s</h4>", getDisplayText(String.valueOf(request.getType()))));

		if (request.getAmount() != null) {
			emailBuilder.append(String.format("<h4>Amount: %s</h4>",
					WebUtil.formatAmount(request.getAmount(), String.valueOf(request.getCurrency()))));
		}

		if (StringUtils.isNotBlank(request.getNarration())) {
			emailBuilder.append(String.format("<h4>Summary: %s</h4>", request.getNarration()));
		}

		emailBuilder.append(String.format("<h4>Initiated By: %s</h4>", request.getInitiatorName()));
		emailBuilder.append(String.format("<p>To verify and approve this request, please login to your Online Banking (%s) " +
						"profile.<br/><br/>", clientName));
		emailBuilder.append("For your security, do not share your login credentials or any verification codes with " +
				"anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>");

		return emailBuilder.toString();
	}

	public static String getServiceRequestApprovedEmailNotification(ServiceRequest request) {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;" +
				"width:75%;padding-top:20px;font-family:Verdana'>Good day,<br/><br/>" +
				String.format("<p>Please be advised that a %s service request has been approved and is ready for processing.</p>",
						getDisplayText(String.valueOf(request.getType()))) +
				"<p>Confirmation details are attached.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	public static String getServiceRequestBatchApprovalRequiredEmailNotification(ServiceRequestBatch batch,
	                                                                             BigDecimal total, int count,
	                                                                             String clientName) {

		var emailBuilder = new StringBuilder("<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;" +
				"width:75%;padding-top:20px;font-family:Verdana'>Good day,<br/><br/>" +
				"A batch of cash instructions has been initiated and requires your approval. Please review the " +
				"details below:");

		emailBuilder.append(String.format("<h4>Reference: %s</h4>", batch.getReference()));
		emailBuilder.append(String.format("<h4>Total Amount: %s</h4>",
				WebUtil.formatAmount(total, String.valueOf(batch.getCurrency()))));
		emailBuilder.append(String.format("<h4>Number of Instructions: %s</h4>", count));
		emailBuilder.append(String.format("<h4>Initiated By: %s</h4>", batch.getInitiatorName()));

		emailBuilder.append(String.format("<p>To verify and approve this batch of cash instructions, please login to " +
				"your Online Banking (%s) profile.<br/><br/>", clientName));
		emailBuilder.append("For your security, do not share your login credentials or any verification codes with " +
				"anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>");

		return emailBuilder.toString();
	}

	/**
	 * Consolidated approval notification — mirrors the single {@code getServiceRequestApprovedEmailNotification}
	 * style (short body + a few at-a-glance fields). The per-instruction detail rides in the attached
	 * combined PDF, exactly as the single cash-instruction email relies on its PDF. One email, one PDF —
	 * replacing the N separate emails the Cash Management team used to receive (and miss).
	 */
	public static String getServiceRequestBatchApprovedEmailNotification(ServiceRequestBatch batch,
	                                                                     List<ServiceRequest> instructions) {

		// Count only the APPROVED instructions — any an approver rejected during review are excluded from
		// the figures Cash Management acts on (rejected entries are not actioned, matching batch payments).
		var approved = instructions.stream()
				.filter(instruction -> instruction.getStatus() == TranStatus.COMPLETED).toList();
		long rejectedCount = instructions.stream()
				.filter(instruction -> instruction.getStatus() == TranStatus.REJECTED).count();

		BigDecimal total = BigDecimal.ZERO;
		for (var instruction : approved) {
			if (instruction.getAmount() != null) total = total.add(instruction.getAmount());
		}
		var currency = String.valueOf(batch.getCurrency());

		var emailBuilder = new StringBuilder("<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;" +
				"width:75%;padding-top:20px;font-family:Verdana'>Good day,<br/><br/>" +
				"<p>Please be advised that a batch of cash instructions has been approved and is ready for " +
				"processing.</p>");

		emailBuilder.append(String.format("<h4>Reference: %s</h4>", batch.getReference()));
		emailBuilder.append(String.format("<h4>Total Amount: %s</h4>", WebUtil.formatAmount(total, currency)));
		emailBuilder.append(String.format("<h4>Number of Instructions: %s</h4>", approved.size()));
		if (rejectedCount > 0) {
			emailBuilder.append(String.format("<h4>Excluded (rejected during review): %s</h4>", rejectedCount));
		}

		emailBuilder.append("<p>Confirmation details are attached.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>");

		return emailBuilder.toString();
	}

	public static String getServiceRequestBatchRejectedEmailNotification(ServiceRequestBatch batch) {

		var emailBuilder = new StringBuilder("<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;" +
				"width:75%;padding-top:20px;font-family:Verdana'>" +
				String.format("Hi %s,<br/><br/>", batch.getInitiatorName()) +
				"We regret to inform you that the following batch of cash instructions you initiated has been rejected:");

		emailBuilder.append(String.format("<h4>Reference: %s</h4>", batch.getReference()));

		if (!CollectionUtils.isEmpty(batch.getRejectedBy())) {
			emailBuilder.append(String.format("<h4>Rejected By: %s</h4>", batch.getRejectedBy().get(0)));
		}

		if (StringUtils.isNotBlank(batch.getRejectedReason())) {
			emailBuilder.append(String.format("<h4>Reason for Rejection: %s</h4>", batch.getRejectedReason()));
		}

		emailBuilder.append("<br/><p>For your security, do not share your login credentials or any verification codes " +
				"with anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>");

		return emailBuilder.toString();
	}

	public static String getUsernameChangeEmailNotification(String firstName, String newUsername) {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;padding-top:20px;" +
				"font-family:Verdana'>" +
				String.format("Hello %s,<br/><br/>", firstName) +
				"Your InnBucks Online Banking profile has been updated.<br/><br/>" +
				String.format("<h4>Your new username is: %s</h4>", newUsername) +
				"<p>If you did not request this change, please contact support immediately.</p>" +
				"<p>For your security, please do not share your username with anyone.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	@SneakyThrows
	public static void validateResendAttempts(int currentAttempts, int maxAttempts) {

		if (currentAttempts >= maxAttempts) {
			log.warn("Too many token resend attempts for {}",
					Objects.requireNonNull(WebUtil.getCurrentUser()).getFullName());
			throw new ValidationException("Too many token resend attempts, please contact support");
		}
	}

	public static String generateToken() {
		SecureRandom secureRandom = new SecureRandom();
		byte[] tokenBytes = new byte[48]; // 48 bytes for a stronger token (384  bits)
		secureRandom.nextBytes(tokenBytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);
	}

	public static String getPermissionDisplayText(SystemPermission permission) {

		if (Objects.isNull(permission)) {
			return "";
		}

		var permAsString = permission.toString();
		permAsString = StringUtils.remove(permAsString, "ROLE_BACK_OFFICE_");
		permAsString = StringUtils.remove(permAsString, "ROLE_CLIENT_");
		permAsString = StringUtils.replace(permAsString, "_", " ");
		return WordUtils.capitalizeFully(permAsString);
	}

	public static void mapTransferType(Transaction transaction, String sourceAccountType) {

		if (TranType.TRANSFER == transaction.getType() && INTERNAL == transaction.getExtendedType()) {
			// A wallet source is signalled either by the linked-account type (individual flow, which
			// resolves a real "WALLET" string) or by the account number itself (batch flow, where
			// back-office and multi-source uploads carry no account type and pass "" here). Consulting
			// isWalletAccount keeps promotion in step with the dispatcher — processRequest already routes
			// on isWalletAccount(source) — otherwise a wallet-sourced batch child stays INTERNAL and is
			// dispatched as P2P (PAYMENT/NONE) instead of WALLET_TO_BANK.
			boolean walletSource = "WALLET".equalsIgnoreCase(sourceAccountType)
					|| isWalletAccount(transaction.getSourceAccount());

			//map wallet to bank
			if (walletSource && !isWalletAccount(transaction.getBeneficiaryAccount())) {
				transaction.setExtendedType(ExtendedType.WALLET_TO_BANK);
			}

			//map bank to wallet
			if (!walletSource && isWalletAccount(transaction.getBeneficiaryAccount())) {
				transaction.setExtendedType(ExtendedType.BANK_TO_WALLET);
			}
		}
	}

	public static String calculatePercentage(long part, long whole) {
		if (whole == 0) return "0.00%";
		double percentage = (100.0 * part) / whole;
		return String.format("%.2f%%", percentage);
	}

	public static String getReference(Transaction transaction) {

		if (TranType.TRANSFER == transaction.getType() && RTGS == transaction.getExtendedType()) {
			int dayOfYear = LocalDate.now().getDayOfYear();
			int year = LocalDate.now().getYear();

			String referencePrefix = String.format("%s%02d%s", "INB", year % 100, dayOfYear);
			return String.format("%s%s", referencePrefix, generateShortReference(Util.getUUId(),
					16 - referencePrefix.length()));

		} else if (ExtendedType.ZIPIT == transaction.getExtendedType()) {
			// 12-char alphanumeric so zimswitch-integration can use it verbatim as the switch RRN
			// (ISO field 37, an-12) instead of re-minting one. That makes a single reference carry the
			// whole ZIPIT: the bankers-realm/Veengu debit leg, the switch credit leg, the ENQUIRY key and
			// the recon system_reference all hold this same value, which is what reconciliation needs.
			// Base62 over a random UUID -> practically unique; resolved once up front and persisted, so a
			// retry or reconciliation ENQUIRY reuses the identical reference.
			return generateShortReference(Util.getUUId(), 12);

		} else {
			var tranRefPrefix = StringUtils.isNotBlank(transaction.getBatchId()) ? "OBBP" : "OB";
			return TransactionUtil.getStan(tranRefPrefix);
		}
	}

	/**
	 * The reversal row that refunds a transfer's bank debit after its credit failed. A BULK line's debit was
	 * the whole basket's, and reversing it would unwind every line, so its row is written ABORTED for manual
	 * handling; any other line's waits PENDING for processPendingReversals.
	 */
	public static SafTransaction debitReversal(Transaction transaction) {
		return debitReversal(transaction, false);
	}

	/**
	 * The same, for a caller that knows whether a batch entry's money may be handed back
	 * (service-config.bulk-entry-refund-enabled). Then a BULK line that was funded from the bank's bulk
	 * disbursement pool gets a row that waits PENDING like any other: it is refunded on its own, by a payout
	 * of its own amount (BulkEntryRefund), and the basket's debit is never reversed. Every other BULK line's
	 * row is still written ABORTED.
	 */
	public static SafTransaction debitReversal(Transaction transaction, boolean refundBulkEntries) {

		var saf = SafTransaction.builder().transaction(transaction).status(TranStatus.PENDING).build();
		if (DebitMode.BULK == transaction.getDebitMode()) {
			saf.setType(SafType.BULK_DEBIT_REVERSAL);
			if (!refundBulkEntries || !BulkEntryRefund.fundedFromTheBanksPool(transaction)) {
				saf.setStatus(TranStatus.ABORTED);
				saf.setResponseDescription("Bulk debit reversals are disabled");
			}
		} else {
			saf.setType(SafType.DEBIT_REVERSAL);
		}
		return saf;
	}

	public static void mapSafResponse(TransactionDto reversalResponse, SafTransaction safTransaction,
	                                  ServiceConfig serviceConfig) {

		safTransaction.setResponseCode(reversalResponse.getResponseCode());
		safTransaction.setResponseDescription(reversalResponse.getResponseDescription());

		if (TransactionUtil.isSuccessful(reversalResponse)) {
			safTransaction.setStatus(TranStatus.COMPLETED);
			safTransaction.getTransaction().setDebitReversed(true);
			safTransaction.setUpstreamReference(reversalResponse.getUpstreamReference());
		} else if (serviceConfig.getReversalFinalResponseCodes().contains(reversalResponse.getResponseCode())) {
			safTransaction.setStatus(TranStatus.COMPLETED);
		}
	}

	public static String getStpMessageActionApprovalRequiredEmailNotification(
			StpMessageActionRequest request, String initiatorName) {

		var emailBuilder = new StringBuilder("<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;" +
				"width:75%;padding-top:20px;font-family:Verdana'>" +
				"Good day,<br/><br/>" +
				"An STP message action has been requested and requires your approval. " +
				"Please review the details below:");

		emailBuilder.append(String.format("<h4>Action: %s</h4>",
				getDisplayText(String.valueOf(request.getActionType()))));
		emailBuilder.append(String.format("<h4>Payment Reference: %s</h4>", request.getPaymentReference()));

		if (request.getAmount() != null && StringUtils.isNotBlank(request.getCurrency())) {
			emailBuilder.append(String.format("<h4>Amount: %s %s</h4>", request.getCurrency(), request.getAmount()));
		}

		// Maker free text — escape or a maker can plant markup in the very email approvers trust.
		emailBuilder.append(String.format("<h4>Reason: %s</h4>", escapeEmailHtml(request.getReason())));
		emailBuilder.append(String.format("<h4>Requested By: %s</h4>", escapeEmailHtml(initiatorName)));

		// No clickable link, like every other back-office notice: staff are trained never to follow a
		// link in an email that asks them to sign in. The payment reference above finds the message.
		emailBuilder.append("<p>To review and approve this request, please login to the back office portal " +
				"and open the message under RTGS &rarr; STP Messages.<br/><br/>" +
				"For your security, do not share your login credentials or any verification codes with " +
				"anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>");

		return emailBuilder.toString();
	}

	public static String getStpMessageActionRejectedEmailNotification(
			StpMessageActionRequest request, String rejectedBy) {

		var emailBuilder = new StringBuilder("<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;" +
				"width:75%;padding-top:20px;font-family:Verdana'>" +
				"Good day,<br/><br/>" +
				"Your STP message action request has been rejected:");

		emailBuilder.append(String.format("<h4>Action: %s</h4>",
				getDisplayText(String.valueOf(request.getActionType()))));
		emailBuilder.append(String.format("<h4>Payment Reference: %s</h4>", request.getPaymentReference()));
		emailBuilder.append(String.format("<h4>Rejected By: %s</h4>", escapeEmailHtml(rejectedBy)));
		// Checker free text — same injection hole as the maker's reason above.
		emailBuilder.append(String.format("<h4>Reason for Rejection: %s</h4>",
				StringUtils.isNotBlank(request.getFailureMessage())
						? escapeEmailHtml(request.getFailureMessage()) : "No reason provided"));

		emailBuilder.append("<p>The message still needs attention. Please login to the back office portal and " +
				"review it under RTGS &rarr; STP Messages.</p>" +
				"<p>For your security, do not share your login credentials or any verification codes with " +
				"anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>");

		return emailBuilder.toString();
	}

	// ---- client dual control (back office onboarding + maintenance) ----
	// Modelled on the OTHER back-office notices (RTGS review, TT request), NOT on STP's two as first
	// built: the reader is told where to log in and shown the site address as plain text, and the
	// body carries NO clickable link. Bank staff are trained never to follow a link in an email that
	// asks them to sign in, and an internal email that does exactly that undoes the training.
	// Broadcasts to approvers open "Good day"; a notice to one named person opens "Hi <name>" — the
	// same split every other flow makes.

	/** The checkers are told a client change is waiting for their decision. */
	public static String getBackOfficeChangeApprovalRequiredEmailNotification(
			BackOfficeChangeRequest request, String initiatorName) {

		var emailBuilder = new StringBuilder("<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;" +
				"width:75%;padding-top:20px;font-family:Verdana'>" +
				"Good day,<br/><br/>" +
				"A change to a client's profile has been initiated and requires your approval. " +
				"Please review the details below:");

		emailBuilder.append(backOfficeChangeSummary(request, initiatorName));
		emailBuilder.append("<p>To review and approve this request, please login to the back office portal " +
				"and open Client Approvals.<br/><br/>");
		emailBuilder.append(backOfficeChangeFooter());

		return emailBuilder.toString();
	}

	/** The maker is told their change was refused, and why. */
	public static String getBackOfficeChangeRejectedEmailNotification(
			BackOfficeChangeRequest request, String makerName, String rejectedBy) {

		var emailBuilder = new StringBuilder("<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;" +
				"width:75%;padding-top:20px;font-family:Verdana'>" +
				String.format("Hi %s,<br/><br/>", escapeEmailHtml(makerName)) +
				"We regret to inform you that the following change you initiated has been rejected:");

		emailBuilder.append(backOfficeChangeSummary(request, null));
		emailBuilder.append(String.format("<h4>Rejected By: %s</h4>", escapeEmailHtml(rejectedBy)));
		// Checker free text — escape, or a checker can plant markup in the maker's mailbox.
		emailBuilder.append(String.format("<h4>Reason for Rejection: %s</h4>",
				StringUtils.isNotBlank(request.getRejectedReason())
						? escapeEmailHtml(request.getRejectedReason()) : "No reason provided"));
		emailBuilder.append("<p>Nothing has been changed on the client's profile. If the change is still " +
				"needed, please initiate it again from the client's page in the back office portal.<br/><br/>");
		emailBuilder.append(backOfficeChangeFooter());

		return emailBuilder.toString();
	}

	/** The maker is told what happened after their change was approved — applied, or not. */
	public static String getBackOfficeChangeOutcomeEmailNotification(
			BackOfficeChangeRequest request, String makerName, String approvedBy) {

		boolean applied = BackOfficeChangeRequestStatus.COMPLETED == request.getStatus();

		var emailBuilder = new StringBuilder("<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;" +
				"width:75%;padding-top:20px;font-family:Verdana'>" +
				String.format("Hi %s,<br/><br/>", escapeEmailHtml(makerName)) +
				(applied
						? "The following change you initiated has been approved and applied:"
						: "The following change you initiated was approved, but it could not be applied. " +
						  "Nothing has been changed on the client's profile:"));

		emailBuilder.append(backOfficeChangeSummary(request, null));
		emailBuilder.append(String.format("<h4>Approved By: %s</h4>", escapeEmailHtml(approvedBy)));
		if (applied) {
			emailBuilder.append("<p>No further action is needed.<br/><br/>");
		} else {
			emailBuilder.append(String.format("<h4>What went wrong: %s</h4>", failureDetail(request)));
			emailBuilder.append("<p>Once the problem is understood, please initiate the change again from " +
					"the client's page in the back office portal.<br/><br/>");
		}
		emailBuilder.append(backOfficeChangeFooter());

		return emailBuilder.toString();
	}

	/**
	 * Every approver is told a change was approved and then did NOT apply. Addressed to them, not a
	 * copy of the maker's notice: "the change you initiated" is untrue of an approver, and the one
	 * thing they need — that the client's record is still wrong, and whose capture it was — is what
	 * a maker-addressed body leaves out.
	 */
	public static String getBackOfficeChangeNotAppliedEmailNotification(
			BackOfficeChangeRequest request, String initiatorName, String approvedBy) {

		var emailBuilder = new StringBuilder("<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;" +
				"width:75%;padding-top:20px;font-family:Verdana'>" +
				"Good day,<br/><br/>" +
				"A change to a client's profile was approved but could not be applied. Nothing has been " +
				"changed on the client's profile. Please review the details below:");

		emailBuilder.append(backOfficeChangeSummary(request, initiatorName));
		emailBuilder.append(String.format("<h4>Approved By: %s</h4>", escapeEmailHtml(approvedBy)));
		emailBuilder.append(String.format("<h4>What went wrong: %s</h4>", failureDetail(request)));
		emailBuilder.append("<p>The request is listed under Client Approvals in the back office portal, " +
				"filtered to &quot;Approved but not applied&quot;. The change has to be initiated again once " +
				"the problem is understood.<br/><br/>");
		emailBuilder.append(backOfficeChangeFooter());

		return emailBuilder.toString();
	}

	/**
	 * The four client-change emails describe the same request the same way — one builder, no drift.
	 *
	 * @param initiatorName the maker, named when the recipient is not already the maker. The services
	 *                      that apply an approved change record the CHECKER as the actor, so a notice
	 *                      that never names the maker leaves "who asked for this?" answerable only by
	 *                      going back to the queue. "Initiated By" is the label every other flow uses.
	 */
	private static String backOfficeChangeSummary(BackOfficeChangeRequest request, String initiatorName) {

		var summary = new StringBuilder();
		summary.append(String.format("<h4>Change: %s</h4>", request.getOperation().label()));

		if (StringUtils.isNotBlank(request.getClientName())) {
			summary.append(String.format("<h4>Client: %s</h4>", escapeEmailHtml(request.getClientName())));
		}
		if (StringUtils.isNotBlank(request.getDisplayName())) {
			summary.append(String.format("<h4>Record: %s</h4>", escapeEmailHtml(request.getDisplayName())));
		}
		if (StringUtils.isNotBlank(initiatorName)) {
			summary.append(String.format("<h4>Initiated By: %s</h4>", escapeEmailHtml(initiatorName)));
		}
		return summary.toString();
	}

	/** The apply-time failure, escaped — it can carry a value the maker typed. */
	private static String failureDetail(BackOfficeChangeRequest request) {

		return StringUtils.isNotBlank(request.getFailureMessage())
				? escapeEmailHtml(request.getFailureMessage()) : "No detail was recorded";
	}

	/** Security line, the site address as PLAIN TEXT (never an anchor — see above), and the logo. */
	/**
	 * Tells a client what the bank changed on their online banking profile once a back office change
	 * has been approved and applied. Every value is escaped: names and emails were typed by staff, and
	 * some came from an uploaded file.
	 */
	public static String getClientChangeEmailNotification(String name, String headline, Map<String, String> details) {

		var emailBuilder = new StringBuilder("<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;" +
				"width:75%;padding-top:20px;font-family:Verdana'>");
		emailBuilder.append(name == null || name.isBlank()
				? "Good day,<br/><br/>"
				: String.format("Hello %s,<br/><br/>", escapeEmailHtml(name.trim())));
		emailBuilder.append(escapeEmailHtml(headline));

		if (details != null && !details.isEmpty()) {
			emailBuilder.append("<ul>");
			details.forEach((label, value) -> emailBuilder.append(String.format("<li>%s: <b>%s</b></li>",
					escapeEmailHtml(label), escapeEmailHtml(value))));
			emailBuilder.append("</ul>");
		} else {
			emailBuilder.append("<br/><br/>");
		}

		emailBuilder.append("<p>If you did not expect this change, please contact InnBucks support straight away.<br/><br/>");
		emailBuilder.append(backOfficeChangeFooter());
		return emailBuilder.toString();
	}

	private static String backOfficeChangeFooter() {

		return "For your security, do not share your login credentials or any verification codes with "
				+ "anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>"
				+ "<p>https://banking.innbucks.co.zw</p>"
				+ "<img style='margin-top: 15px;' width='50%' height='50%' "
				+ "src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>"
				+ "</div>";
	}

	public static String getBeneficiaryApprovalRequiredEmailNotification(Beneficiary beneficiary, String clientName) {

		var emailBuilder = new StringBuilder("<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;" +
				"width:75%;padding-top:20px;font-family:Verdana'>" +
				"Good day,<br/><br/>" +
				"A beneficiary has been added and requires your approval. Please review the details below:");

		emailBuilder.append(String.format("<h4>Beneficiary Type: %s</h4>", getDisplayText(String.valueOf(beneficiary.getType()))));
		emailBuilder.append(String.format("<h4>Beneficiary Name: %s</h4>", beneficiary.getName()));

		if (StringUtils.isNotBlank(beneficiary.getBankName())) {
			emailBuilder.append(String.format("<h4>Beneficiary Bank: %s</h4>", beneficiary.getBankName()));
		}

		emailBuilder.append(String.format("<h4>Account Name: %s</h4>", beneficiary.getAccountName()));
		emailBuilder.append(String.format("<h4>Initiated By: %s</h4>", beneficiary.getInitiatorName()));

		emailBuilder.append(String.format("<p>To verify and approve this beneficiary, please login to your Online Banking (%s) " +
				"profile.<br/><br/>", clientName));
		emailBuilder.append("For your security, do not share your login credentials or any verification codes with " +
				"anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>");

		return emailBuilder.toString();
	}

	public static String getBeneficiaryRejectedEmailNotification(Beneficiary beneficiary) {

		var emailBuilder = new StringBuilder("<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;" +
				"width:75%;padding-top:20px;font-family:Verdana'>" +
				String.format("Hi %s,<br/><br/>", beneficiary.getInitiatorName()) +
				"We regret to inform you that the following beneficiary you added has been rejected:");

		emailBuilder.append(String.format("<h4>Beneficiary Name: %s</h4>", beneficiary.getName()));

		if (!CollectionUtils.isEmpty(beneficiary.getRejectedBy())) {
			emailBuilder.append(String.format("<h4>Rejected By: %s</h4>", beneficiary.getRejectedBy().get(0)));
		}

		emailBuilder.append(String.format("<h4>Reason for Rejection: %s</h4>",
				StringUtils.isNotBlank(beneficiary.getRejectedReason()) ? beneficiary.getRejectedReason() : "No reason provided"));
		emailBuilder.append("<br/><p>For your security, do not share your login credentials or any verification codes with " +
				"anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>");

		return emailBuilder.toString();
	}

	public static String getBatchApprovalRequiredEmailNotification(Batch batch, java.math.BigDecimal totalAmount,
	                                                               int entryCount, String clientName) {

		var emailBuilder = new StringBuilder("<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;" +
				"width:75%;padding-top:20px;font-family:Verdana'>" +
				"Good day,<br/><br/>" +
				"A batch payment has been initiated and requires your approval. Please review the details below:");

		emailBuilder.append(String.format("<h4>Total Amount: %s</h4>",
				WebUtil.formatAmount(totalAmount, String.valueOf(batch.getCurrency()))));
		emailBuilder.append(String.format("<h4>Payments: %s</h4>", entryCount));
		if (StringUtils.isNotBlank(batch.getReference())) {
			emailBuilder.append(String.format("<h4>Reference: %s</h4>", batch.getReference()));
		}
		emailBuilder.append(String.format("<h4>Initiated By: %s</h4>", batch.getInitiatorName()));

		emailBuilder.append(String.format("<p>To verify and approve this batch payment, please login to your Online " +
				"Banking (%s) profile.<br/><br/>", clientName));
		emailBuilder.append("For your security, do not share your login credentials or any verification codes with " +
				"anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>");

		return emailBuilder.toString();
	}

	public static String getStandingOrderApprovalRequiredEmailNotification(StandingOrder order, String clientName) {

		var emailBuilder = new StringBuilder("<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;" +
				"width:75%;padding-top:20px;font-family:Verdana'>" +
				"Good day,<br/><br/>" +
				"A standing order has been initiated and requires your approval. Please review the details below:");

		emailBuilder.append(String.format("<h4>Amount: %s</h4>",
				WebUtil.formatAmount(order.getAmount(), String.valueOf(order.getCurrency()))));
		if (StringUtils.isNotBlank(order.getNarration())) {
			emailBuilder.append(String.format("<h4>Narration: %s</h4>", order.getNarration()));
		}
		emailBuilder.append(String.format("<h4>Frequency: %s</h4>", getDisplayText(String.valueOf(order.getFrequency()))));
		emailBuilder.append(String.format("<h4>First Payment: %s</h4>", WebUtil.formatEmailDate(order.getStartDate())));
		emailBuilder.append(String.format("<h4>Initiated By: %s</h4>", order.getInitiatorName()));

		emailBuilder.append(String.format("<p>To verify and approve this standing order, please login to your Online Banking (%s) " +
				"profile.<br/><br/>", clientName));
		emailBuilder.append("For your security, do not share your login credentials or any verification codes with " +
				"anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>");

		return emailBuilder.toString();
	}

	public static String getStandingOrderRejectedEmailNotification(StandingOrder order) {

		var emailBuilder = new StringBuilder("<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;" +
				"width:75%;padding-top:20px;font-family:Verdana'>" +
				String.format("Hi %s,<br/><br/>", order.getInitiatorName()) +
				"We regret to inform you that the following standing order has been rejected:");

		emailBuilder.append(String.format("<h4>Amount: %s</h4>",
				WebUtil.formatAmount(order.getAmount(), String.valueOf(order.getCurrency()))));

		if (StringUtils.isNotBlank(order.getNarration())) {
			emailBuilder.append(String.format("<h4>Narration: %s</h4>", order.getNarration()));
		}

		if (!CollectionUtils.isEmpty(order.getRejectedBy())) {
			emailBuilder.append(String.format("<h4>Rejected By: %s</h4>", order.getRejectedBy().get(0)));
		}

		emailBuilder.append(String.format("<h4>Reason for Rejection: %s</h4>",
				StringUtils.isNotBlank(order.getRejectedReason()) ? order.getRejectedReason() : "No reason provided"));
		emailBuilder.append("<br/><p>For your security, do not share your login credentials or any verification codes with " +
				"anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>");

		return emailBuilder.toString();
	}

	public static String getStandingOrderActivatedEmailNotification(StandingOrder order) {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;padding-top:20px;" +
				"font-family:Verdana'>" +
				String.format("Hi %s,<br/><br/>", order.getInitiatorName()) +
				"Your standing order is now active." +
				String.format("<h4>Amount: %s</h4>", WebUtil.formatAmount(order.getAmount(),
						String.valueOf(order.getCurrency()))) +
				String.format("<h4>Beneficiary: %s</h4>", order.getBeneficiaryName()) +
				String.format("<h4>Frequency: %s</h4>", getDisplayText(String.valueOf(order.getFrequency()))) +
				String.format("<h4>First Payment: %s</h4>", WebUtil.formatEmailDate(order.getNextExecutionDate())) +
				"<p>You can pause, resume, or cancel this standing order from your Online Banking profile at any time.<br/><br/>" +
				"For your security, do not share your login credentials or any verification codes with " +
				"anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	public static String getStandingOrderExecutionRetryEmailNotification(StandingOrder order, String errorMessage) {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;padding-top:20px;" +
				"font-family:Verdana'>" +
				String.format("Hi %s,<br/><br/>", order.getInitiatorName()) +
				"A standing order payment attempt failed and is scheduled for retry on the next business day." +
				String.format("<h4>Amount: %s</h4>", WebUtil.formatAmount(order.getAmount(),
						String.valueOf(order.getCurrency()))) +
				String.format("<h4>Beneficiary: %s</h4>", order.getBeneficiaryName()) +
				String.format("<h4>Retry Date: %s</h4>", WebUtil.formatEmailDate(order.getNextExecutionDate())) +
				String.format("<h4>Reason: %s</h4>",
						StringUtils.isNotBlank(errorMessage) ? errorMessage : "Unknown error") +
				"<p>No action is required — the payment will be retried automatically. " +
				"You can pause or cancel this standing order from your Online Banking profile if needed.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	public static String getStandingOrderExecutionFailureEmailNotification(StandingOrder order, String errorMessage) {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;padding-top:20px;" +
				"font-family:Verdana'>" +
				String.format("Hi %s,<br/><br/>", order.getInitiatorName()) +
				"A scheduled standing order payment could not be processed after retries and has been skipped." +
				String.format("<h4>Amount: %s</h4>", WebUtil.formatAmount(order.getAmount(),
						String.valueOf(order.getCurrency()))) +
				String.format("<h4>Beneficiary: %s</h4>", order.getBeneficiaryName()) +
				String.format("<h4>Reason: %s</h4>",
						StringUtils.isNotBlank(errorMessage) ? errorMessage : "Unknown error") +
				String.format("<h4>Next Payment Date: %s</h4>", WebUtil.formatEmailDate(order.getNextExecutionDate())) +
				"<p>The standing order remains active and will attempt the next monthly payment as planned. " +
				"Please review it from your Online Banking profile.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	public static String getStandingOrderAutoPausedEmailNotification(StandingOrder order, String errorMessage) {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;padding-top:20px;" +
				"font-family:Verdana'>" +
				String.format("Hi %s,<br/><br/>", order.getInitiatorName()) +
				"Your standing order has been automatically paused after 3 consecutive failed payments." +
				String.format("<h4>Amount: %s</h4>", WebUtil.formatAmount(order.getAmount(),
						String.valueOf(order.getCurrency()))) +
				String.format("<h4>Beneficiary: %s</h4>", order.getBeneficiaryName()) +
				String.format("<h4>Last Failure Reason: %s</h4>",
						StringUtils.isNotBlank(errorMessage) ? errorMessage : "Unknown error") +
				"<p>Please review the standing order and resume it from your Online Banking profile " +
				"once the underlying issue (e.g. insufficient funds, invalid beneficiary) has been resolved.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	public static String getStandingOrderCompletedEmailNotification(StandingOrder order) {

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;padding-top:20px;" +
				"font-family:Verdana'>" +
				String.format("Hi %s,<br/><br/>", order.getInitiatorName()) +
				"Your standing order has run to completion. No further payments will be made." +
				String.format("<h4>Amount per Payment: %s</h4>", WebUtil.formatAmount(order.getAmount(),
						String.valueOf(order.getCurrency()))) +
				String.format("<h4>Beneficiary: %s</h4>", order.getBeneficiaryName()) +
				"<p>You can review the full payment history from your Online Banking profile. " +
				"To set up a new schedule, create another standing order.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}

	public static String getRtgsReviewNotificationEmailBody(Transaction transaction, String customerName) {

		String reviewReason = transaction.getNotificationReviewReasonCode() == NotificationReviewReasonCode.PARTICIPANT_FLAGGED
				? "Customer flagged for manual review"
				: "Amount exceeds threshold";

		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;padding-top:20px;" +
				"font-family:Verdana'>Good day,<br/><br/>" +
				"An RTGS transaction has been flagged for manual review before straight through processing (STP). Please review the details below:" +
				String.format("<h4>Customer: %s</h4>", customerName) +
				String.format("<h4>Reference: %s</h4>", transaction.getReference()) +
				String.format("<h4>Amount: %s</h4>", WebUtil.formatAmount(transaction.getAmount(),
						String.valueOf(transaction.getCurrency()))) +
				String.format("<h4>Beneficiary: %s</h4>", transaction.getBeneficiaryName()) +
				String.format("<h4>Beneficiary Bank: %s</h4>", transaction.getBeneficiaryBankName()) +
				String.format("<h4>Review Reason: %s</h4>", reviewReason) +
				"<p>To approve or reject this transaction, please login to the back office portal.<br/><br/>" +
				"For your security, do not share your login credentials or any verification codes with " +
				"anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>" +
				"<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}
}
