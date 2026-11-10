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
import zw.co.innbucks.online.banking.util.WebUtil;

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

		// Treat a cross-department transaction as not-found — don't reveal another team's work.
		if (tranOptional.isEmpty() || !WebUtil.hasGroupAccess(tranOptional.get().getGroupId())) {
			return new ModelAndView("redirect:/back-office/transactions");
		}

		// The bank's own tax payment has its own screen, permissions and approvers. Sent there, a teller
		// is refused by that screen's rule instead of being shown buttons that cannot work here.
		if (transactionService.isBankTaxPayment(tranOptional.get())) {
			return new ModelAndView("redirect:/back-office/bank-tax/payments/" + transactionId);
		}

		var modelView = new ModelAndView("backoffice/retail/transaction-details");
		modelView.addObject("transaction", mapper.mapFromDomain(tranOptional.get()));

		return modelView;
	}
}
