package zw.co.innbucks.online.banking.controller.view.client;

import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.mapper.TransactionMapper;
import zw.co.innbucks.online.banking.service.TransactionService;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/transactions")
public class ClientTransactionController {

	final TransactionService service;
	final TransactionMapper  mapper;

	@GetMapping
	public ModelAndView index() {

		return new ModelAndView("client/transactions");
	}

	@SneakyThrows
	@GetMapping(value = "/{transactionId}")
	public ModelAndView transactionDetails(@PathVariable String transactionId) {

		var tranOptional = service.get(transactionId);

		if (tranOptional.isEmpty()) {
			throw new ValidationException("Invalid request");
		}

		var modelView = new ModelAndView("client/transaction-details");
		// TELEGRAPHIC: the TT form data the template renders is loaded on demand, not as
		// a JPA association — no-op for every other transfer type.
		modelView.addObject("transaction",
				mapper.mapFromDomain(service.withTelegraphicTransferDetails(tranOptional.get())));

		return modelView;
	}

}
