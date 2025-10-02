package zw.co.innbucks.online.banking.controller;

import jakarta.servlet.http.HttpServletRequest;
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
	protected static final String          ERROR_MESSAGE = "errorMessage";

	@GetMapping(value = "/login")
	public ModelAndView login(HttpServletRequest request,
	                          @RequestParam(required = false) String error,
	                          @RequestParam(required = false) String expired,
	                          @RequestParam(required = false) String logout) {

		var modelAndView = new ModelAndView("auth/login");
		var session = request.getSession(false);

		if ("success".equals(logout)) {
			modelAndView.addObject(ERROR_MESSAGE, "You have been logged out successfully!");
		}

		if ("invalid".equals(expired)) {
			modelAndView.addObject(ERROR_MESSAGE, "Invalid session, please login again");
		} else if ("session".equals(expired)) {
			modelAndView.addObject(ERROR_MESSAGE, "Session expired, please login again");
		}

		if ("unauth".equals(error)) {
			modelAndView.addObject(ERROR_MESSAGE, "Please login to access this page");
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

				modelAndView.addObject(ERROR_MESSAGE, errorMessage);
				session.removeAttribute(WebAttributes.AUTHENTICATION_EXCEPTION);
			}
		}

		return modelAndView;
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

}
