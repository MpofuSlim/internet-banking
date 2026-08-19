package zw.co.innbucks.online.banking.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.AccountExpiredException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.CredentialsExpiredException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.WebAttributes;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.authentication.session.SessionAuthenticationException;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.stereotype.Controller;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import zw.co.innbucks.online.banking.domain.exception.InvalidPasswordResetTokenException;
import zw.co.innbucks.online.banking.service.SecurityService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.Objects;

@Slf4j
@Controller()
@RequiredArgsConstructor
@RequestMapping(value = "/auth")
public class AuthController {

	protected final        SecurityService securityService;
	protected final        RequestCache    requestCache;
	protected static final String          ERROR_MESSAGE = "errorMessage";
	protected static final String          MESSAGE_TYPE  = "messageType";

	// Bootstrap alert-soft-* variant for the login message. Not every message is a failure: a successful
	// sign-out and an explained session bounce were both rendering in error red. Paths that set no type
	// (the flash-attribute redirects from MFA / password reset) are genuine errors and default to danger.
	private static final String SUCCESS = "success";
	private static final String WARNING = "warning";
	private static final String INFO    = "info";

	@GetMapping(value = "/login")
	public ModelAndView login(HttpServletRequest request,
	                          @RequestParam(required = false) String error,
	                          @RequestParam(required = false) String expired,
	                          @RequestParam(required = false) String logout) {

		var modelAndView = new ModelAndView("auth/login");
		var session = request.getSession(false);

		if ("success".equals(logout)) {
			addMessage(modelAndView, "You have been logged out successfully!", SUCCESS);
		}

		// Both bounces now preserve the page the user was on, so the copy promises the resume rather than
		// just reporting the failure. "session" is the concurrent-login kick, "invalid" is a dead session —
		// the kick is worth flagging (it may not have been you), a timeout is merely informational.
		if ("invalid".equals(expired)) {
			addMessage(modelAndView, "Session timed out. Sign in to pick up where you left off.", INFO);
		} else if ("session".equals(expired)) {
			addMessage(modelAndView, "Signed out — your account was used on another device.", WARNING);
		} else if ("account".equals(expired)) {
			// SessionValidityInterceptor's emergency stop: the account was deactivated or removed
			// mid-session. Landing here with no explanation reads as a random logout.
			addMessage(modelAndView, "Your account is no longer active. Please contact support for assistance.",
					WARNING);
		}

		if ("unauth".equals(error)) {
			addMessage(modelAndView, "Please sign in to access that page.", INFO);
		}

		if (!Objects.isNull(session)) {
			var ex = (AuthenticationException) session.getAttribute(WebAttributes.AUTHENTICATION_EXCEPTION);
			String errorMessage;

			if (!Objects.isNull(ex)) {
				if (ex instanceof BadCredentialsException) {
					errorMessage = "Incorrect username or password. Your account will be locked after 3 failed " +
							"attempts.";
				} else if (ex instanceof SessionAuthenticationException) {
					errorMessage = "An active session has been detected. Please log out of any other devices or " +
							"browsers and try again.";
				} else if (ex instanceof LockedException || ex instanceof DisabledException
						|| ex instanceof AccountExpiredException || ex instanceof CredentialsExpiredException) {
					errorMessage = "Your account is locked or inactive. Please contact support for assistance.";
				} else {
					log.error("Error processing authentication", ex);
					errorMessage = "Something went wrong. Please try again shortly.";
				}

				// A failed sign-in attempt IS an error — this one stays red.
				modelAndView.addObject(ERROR_MESSAGE, errorMessage);
				session.removeAttribute(WebAttributes.AUTHENTICATION_EXCEPTION);
			}
		}

		return modelAndView;
	}

	private void addMessage(ModelAndView modelAndView, String message, String type) {

		modelAndView.addObject(ERROR_MESSAGE, message);
		modelAndView.addObject(MESSAGE_TYPE, type);
	}

	@GetMapping(value = "/change-password/{token}")
	public ModelAndView changePassword(@PathVariable String token, HttpServletRequest request,
	                                   RedirectAttributes redirectAttributes) {

		new SecurityContextLogoutHandler().logout(request, null, null);
		try {
			securityService.validatePasswordResetToken(token);
		} catch (InvalidPasswordResetTokenException e) {
			log.warn("Invalid password reset token '{}' received from {}  with IP: {}",
					token, WebUtil.getDeviceDetails(), WebUtil.getClientIpAddress());
			redirectAttributes.addFlashAttribute(ERROR_MESSAGE, "Invalid or expired password reset link. Please " +
					"request a new one or contact support for assistance.");
			return new ModelAndView("redirect:/auth/login");
		}

		var modelAndView = new ModelAndView("auth/change-password");
		modelAndView.addObject("token", token);

		return modelAndView;
	}

	@GetMapping(value = "/multi-factor-auth")
	public ModelAndView multiFactorAuth(HttpServletRequest request, RedirectAttributes redirectAttributes) {

		HttpSession session = request.getSession(false);

		if (Objects.nonNull(session)) {
			var multiFactorActionId = (String) session.getAttribute("multiFactorActionId");
			var multiFactorTokenReference = (String) session.getAttribute("multiFactorTokenReference");
			var tokenDeliveryChannel = (String) session.getAttribute("tokenDeliveryChannel");
			var multiFactorAuthenticated = (String) session.getAttribute("multiFactorAuthenticated");

			if (StringUtils.hasText(multiFactorAuthenticated) && "true".equalsIgnoreCase(multiFactorAuthenticated)) {
				return new ModelAndView("redirect:/");
			} else if (StringUtils.hasText(multiFactorActionId) && StringUtils.hasText(multiFactorTokenReference)
					&& StringUtils.hasText(tokenDeliveryChannel)) {
				var modelAndView = new ModelAndView("auth/multi-factor-auth");

				modelAndView.addObject("actionId", multiFactorActionId);
				modelAndView.addObject("reference", multiFactorTokenReference);
				var deliveryChannelDisplay = "sms".equalsIgnoreCase(tokenDeliveryChannel) ? "phone via SMS" : "email";
				modelAndView.addObject("deliveryChannel", deliveryChannelDisplay);

				return modelAndView;
			}
		}

		new SecurityContextLogoutHandler().logout(request, null, null);
		redirectAttributes.addFlashAttribute(ERROR_MESSAGE, "Invalid session, please login");
		return new ModelAndView("redirect:/auth/login");
	}

	/**
	 * Lands a fully-authenticated user back on the page they were bounced from, or the dashboard if there
	 * is nothing to resume. MFA completes over AJAX, so the browser has no server redirect to ride at that
	 * point — the multi-factor page sends it here once the code is verified.
	 * <p>
	 * The MFA check is a guard, not decoration: /auth/** is permitAll and is excluded from
	 * MultiFactorAuthInterceptor, so a user parked at the challenge can reach this endpoint. Consuming the
	 * saved request for them would burn the target before they finish logging in — the very bug this fixes.
	 * They are sent back to the challenge with the saved request left intact.
	 */
	@GetMapping(value = "/resume")
	public ModelAndView resume(HttpServletRequest request, HttpServletResponse response) {

		var currentUser = WebUtil.getCurrentUser();

		if (Objects.isNull(currentUser)) {
			return new ModelAndView("redirect:/auth/login");
		}

		var session = request.getSession(false);
		var multiFactorAuthenticated = Objects.isNull(session)
				? null
				: (String) session.getAttribute("multiFactorAuthenticated");

		if (!StringUtils.hasText(multiFactorAuthenticated) || !"true".equalsIgnoreCase(multiFactorAuthenticated)) {
			return new ModelAndView("redirect:/auth/multi-factor-auth");
		}

		var savedRequest = requestCache.getRequest(request, response);

		if (Objects.isNull(savedRequest)) {
			return new ModelAndView("redirect:/");
		}

		requestCache.removeRequest(request, response);
		return new ModelAndView("redirect:" + savedRequest.getRedirectUrl());
	}

}
