package zw.co.innbucks.online.banking.controller.view.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.online.banking.domain.mapper.TransactionMapper;
import zw.co.innbucks.online.banking.service.TransactionService;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/back-office/transactions")
public class BackOfficeTransactionController {

	protected final TransactionMapper  mapper;
	protected final TransactionService transactionService;

	@GetMapping()
	public ModelAndView index() {
		return new ModelAndView("backoffice/retail/transaction-history");
	}

	@GetMapping(value = "{transactionId}")
	public ModelAndView transactionDetails(@PathVariable String transactionId) {

		var tranOptional = transactionService.get(transactionId);

		if (tranOptional.isEmpty()) {
			return new ModelAndView("redirect:/back-office/transactions");
		}

		var modelView = new ModelAndView("backoffice/retail/transaction-details");
		modelView.addObject("transaction", mapper.mapFromDomain(tranOptional.get()));

		return modelView;
	}
}
