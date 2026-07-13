package zw.co.innbucks.online.banking.controller.view.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import zw.co.innbucks.online.banking.domain.mapper.TransactionMapper;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.util.WebUtil;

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

	@GetMapping(value = "/{transactionId}")
	public ModelAndView transactionDetails(@PathVariable String transactionId,
	                                       RedirectAttributes redirectAttributes) {

		// Scope the lookup to the signed-in client — an unscoped get() lets any authenticated
		// client open another client's transaction detail page by guessing/knowing its UUID (IDOR).
		var tranOptional = service.getClientTransaction(WebUtil.getParticipantId(), transactionId);

		if (tranOptional.isEmpty()) {
			// Not found OR not owned (the lookup is client-scoped) — send the user back to their list
			// with a toast instead of a bare error string. "Not found" also avoids revealing that the
			// id belongs to another client. The flash surfaces via the layout's flash→toast bridge.
			redirectAttributes.addFlashAttribute("flashError", "Transaction not found");
			return new ModelAndView("redirect:/transactions");
		}

		var modelView = new ModelAndView("client/transaction-details");
		// TELEGRAPHIC: the TT form data the template renders is loaded on demand, not as
		// a JPA association — no-op for every other transfer type.
		modelView.addObject("transaction",
				mapper.mapFromDomain(service.withTelegraphicTransferDetails(tranOptional.get())));

		return modelView;
	}

}
