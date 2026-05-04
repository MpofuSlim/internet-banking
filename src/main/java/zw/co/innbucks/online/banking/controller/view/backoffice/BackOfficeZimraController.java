package zw.co.innbucks.online.banking.controller.view.backoffice;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;

@Controller
@RequestMapping(path = "/back-office/zimra/")
public class BackOfficeZimraController {

	@GetMapping("tin-verification")
	public ModelAndView tinVerification() {

		return new ModelAndView("backoffice/zimra/tin-verification");
	}

	@GetMapping("customs")
	public ModelAndView customs() {

		return new ModelAndView("backoffice/zimra/customs");
	}
}
