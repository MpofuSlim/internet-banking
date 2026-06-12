package zw.co.innbucks.online.banking.controller;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.util.WebUtil;

@Slf4j
@Controller
public class HomeController {

	@GetMapping
	public ModelAndView index() {

		// Clients keep the client home; staff land on the back-office dashboard.
		// A user holding both roles is treated as a client — the dashboard stays
		// reachable through the sidebar pages they are authorised for.
		var permissions = WebUtil.getPermissions();
		boolean isClient = permissions.contains("ROLE_CLIENT");
		boolean isBackOffice = permissions.contains("ROLE_ADMIN")
				|| SystemPermission.backOfficePermissions().stream()
						.anyMatch(p -> permissions.contains(p.name()));

		if (!isClient && isBackOffice) {
			return getBackOfficeIndex();
		}

		return getClientIndex();
	}


	private ModelAndView getClientIndex() {

		var model = new ModelAndView("client/index");
		//todo check for null pointer or ensure security is in place
		model.addObject("termsAccepted", WebUtil.getCurrentUser().isTermsAccepted());

		return model;

	}

	private ModelAndView getBackOfficeIndex() {

		var model = new ModelAndView("backoffice/index");
		// The terms interceptor redirects non-accepted users to "/", so the
		// dashboard must host the same acceptance modal as the client home.
		model.addObject("termsAccepted", WebUtil.getCurrentUser().isTermsAccepted());

		return model;
	}

	@GetMapping(value = "/support")
	public ModelAndView login() {

		return new ModelAndView("home/support");
	}


}
