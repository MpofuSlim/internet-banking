package zw.co.innbucks.online.banking.controller.view.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.core.model.BankTranType;
import zw.co.innbucks.online.banking.domain.mapper.TransactionMapper;
import zw.co.innbucks.online.banking.service.AuthProfileService;
import zw.co.innbucks.online.banking.service.TransactionService;

import java.util.Optional;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = {"/back-office/retail/transactions", "/back-office/transactions"})
public class BackOfficeTransactionController {

	protected final TransactionMapper  mapper;
	protected final AuthProfileService authProfileService;
	protected final TransactionService transactionService;

	@GetMapping()
	public ModelAndView index() {
		return new ModelAndView("backoffice/retail/transaction-history");
	}

	@GetMapping(value = "{transactionId}")
	public ModelAndView transactionDetails(@PathVariable String transactionId) {

		var tranOptional = transactionService.get(transactionId);

		if (tranOptional.isEmpty()) {
			return new ModelAndView("redirect:/back-office/retail/transactions");
		}

		var modelView = new ModelAndView("backoffice/retail/transaction-details");
		modelView.addObject("transaction", mapper.mapFromDomain(tranOptional.get()));

		return modelView;
	}

	@GetMapping(value = "rtgs-transfer")
	public ModelAndView getRtgsTransfer() {

		var modelView = new ModelAndView("backoffice/retail/rtgs-transfer");
		var rtgsBanks = authProfileService.getBanksByTranType(Optional.of(BankTranType.RTGS));
		modelView.addObject("banks", rtgsBanks);
		return modelView;
	}

}
