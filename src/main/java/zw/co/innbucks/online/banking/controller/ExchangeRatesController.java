package zw.co.innbucks.online.banking.controller;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.online.banking.service.AuthProfileService;

import java.security.Principal;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/exchange-rates")
public class ExchangeRatesController {

	final AuthProfileService authProfileService;

	@GetMapping()
	public ModelAndView index(Principal principal) {

		var viewName = principal != null ? "exchange-rates/index" : "public/exchange-rates";
		return new ModelAndView(viewName);
	}
}
