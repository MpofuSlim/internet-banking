package zw.co.innbucks.web.banking.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.web.WebAttributes;
import org.springframework.stereotype.Controller;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.web.banking.domain.exception.InvalidPasswordResetTokenException;
import zw.co.innbucks.web.banking.service.SecurityService;

import java.util.Objects;

@Slf4j
@Controller()
@RequiredArgsConstructor
@RequestMapping(value = "/auth")
public class AuthController {

	final SecurityService securityService;

	@GetMapping(value = "/login")
	public ModelAndView login() {

		return new ModelAndView("auth/login");
	}

	@GetMapping(value = "/change-password/{token}")
	public ModelAndView changePassword(@PathVariable String token, HttpServletRequest request) {

		try {
			securityService.validatePasswordResetToken(token);
		} catch (InvalidPasswordResetTokenException e) {
			log.warn(String.format("Received invalid password reset token %s, request will be rejected", token));
			HttpSession session = request.getSession(true);
			session.setAttribute(WebAttributes.AUTHENTICATION_EXCEPTION, e);
			return new ModelAndView("redirect:/auth/login");
		}

		var modelAndView = new ModelAndView("auth/change-password");
		modelAndView.addObject("token", token);

		return modelAndView;
	}

	@GetMapping(value = "/multi-factor-auth")
	public ModelAndView multiFactorAuth(HttpServletRequest request) {

		HttpSession session = request.getSession(false);

		if (Objects.isNull(session)){
			return new ModelAndView("redirect:/auth/logout");
		}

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
			modelAndView.addObject("deliveryChannel", tokenDeliveryChannel);

			return modelAndView;
		}

		//todo maybe add some error message
		return new ModelAndView("redirect:/auth/logout");
	}

}
