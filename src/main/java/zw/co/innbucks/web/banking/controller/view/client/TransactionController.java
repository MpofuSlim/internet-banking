package zw.co.innbucks.web.banking.controller.view.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/transactions")
public class TransactionController {

	@GetMapping
	public ModelAndView index() {

		return new ModelAndView("client/transactions");
	}

	@GetMapping(value = "/{transactionId}")
	public ModelAndView transactionDetails(@PathVariable String transactionId) {

		return new ModelAndView("client/transaction-details");
	}

}
