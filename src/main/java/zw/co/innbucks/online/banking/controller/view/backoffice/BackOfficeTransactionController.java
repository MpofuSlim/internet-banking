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

	/** The answer for a transaction that is not there, and for one this viewer may not see. */
	static final String NOT_FOUND = "redirect:/back-office/transactions";

	protected final TransactionMapper  mapper;
	protected final TransactionService transactionService;

	@GetMapping()
	public ModelAndView index() {
		return new ModelAndView("backoffice/retail/transaction-history");
	}

	@GetMapping(value = "{transactionId}")
	public ModelAndView transactionDetails(@PathVariable String transactionId) {

		// ONE detail address for every back-office transaction. The URL rule admits a holder of ANY
		// kind's view permission, so the row decides here: it must be this participant's, in the
		// viewer's department, and of a kind the viewer may see. Each miss answers exactly like a row
		// that does not exist, so nothing confirms another team's work or another kind's.
		var tranOptional = transactionService.getClientTransaction(WebUtil.getParticipantId(), transactionId)
				.filter(transaction -> WebUtil.hasGroupAccess(transaction.getGroupId()));
		if (tranOptional.isEmpty()) {
			return new ModelAndView(NOT_FOUND);
		}

		var kind = transactionService.backOfficeKindOf(tranOptional.get());
		if (!kind.mayView()) {
			return new ModelAndView(NOT_FOUND);
		}

		var modelView = new ModelAndView("backoffice/retail/transaction-details");
		modelView.addObject("transaction", mapper.mapFromDomain(tranOptional.get()));
		// The page is the same for every kind; the kind says where its buttons post and which of them
		// this viewer's permissions cover. A button whose POST would answer Access denied is not shown.
		modelView.addObject("apiBase", kind.getApiBase());
		modelView.addObject("canDecide", kind.mayApprove());
		modelView.addObject("canCancel", kind.mayInitiate());

		return modelView;
	}
}
