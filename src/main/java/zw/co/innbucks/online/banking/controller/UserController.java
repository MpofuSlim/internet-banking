package zw.co.innbucks.online.banking.controller;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;

@Slf4j
@Controller
@RequestMapping(value = "/user/")
public class UserController {

	@GetMapping(value = "profile")
	public ModelAndView index() {
		return new ModelAndView("user/user-profile");
	}

}
