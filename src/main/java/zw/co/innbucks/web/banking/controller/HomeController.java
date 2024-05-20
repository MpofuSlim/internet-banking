package zw.co.innbucks.web.banking.controller;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.servlet.ModelAndView;

@Slf4j
@Controller
public class HomeController {

	@GetMapping
	public ModelAndView index() {

		return getClientIndex();
//		return new ModelAndView("home/default");
	}


	private ModelAndView getClientIndex() {

		return new ModelAndView("client/index");

	}

	@GetMapping(value = "/support")
	public ModelAndView login() {

		return new ModelAndView("home/support");
	}


}
