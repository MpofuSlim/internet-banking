package zw.co.innbucks.online.banking.controller.view.backoffice;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;

/**
 * The "Unconfirmed payments" queue (wallet transfers and utility payments). Gated by the {@code WALLET_OUTCOME_PROCESS} matcher in
 * SecurityConfig; the page loads its rows from BackOfficeWalletOutcomeApiController.
 */
@Controller
@RequestMapping(path = "/back-office/transactions/wallet-outcomes")
public class BackOfficeWalletOutcomeController {

	@GetMapping
	public ModelAndView index() {
		return new ModelAndView("backoffice/transactions/wallet-outcomes");
	}
}
