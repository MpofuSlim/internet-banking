package zw.co.innbucks.online.banking.controller;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.online.banking.util.WebUtil;

@Slf4j
@Controller
public class HomeController {

	@GetMapping
	public ModelAndView index() {

		return getClientIndex();
	}


	private ModelAndView getClientIndex() {

		var model = new ModelAndView("client/index");
		//todo check for null pointer or ensure security is in place
		model.addObject("termsAccepted", WebUtil.getCurrentUser().isTermsAccepted());

		return model;

	}

	@GetMapping(value = "/support")
	public ModelAndView login() {

		return new ModelAndView("home/support");
	}


}
