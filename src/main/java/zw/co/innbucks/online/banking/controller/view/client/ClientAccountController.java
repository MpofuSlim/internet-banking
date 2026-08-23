package zw.co.innbucks.online.banking.controller.view.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.util.WebUtil;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/accounts")
public class ClientAccountController {

	protected final ClientAccountService accountService;
	protected final ClientAccountMapper  accountMapper;

	@GetMapping
	public ModelAndView index() {

		var modelView = new ModelAndView("client/accounts");
		var accounts = accountService.getClientAccounts(WebUtil.getParticipantId(), false);
		modelView.addObject("accounts", accountMapper.mapFromDomainList(accounts));
		modelView.addObject("clientId", WebUtil.getParticipantId());
		return modelView;
	}

	@GetMapping(value = "/{accountId}/details")
	public ModelAndView accountDetails(@PathVariable String accountId, RedirectAttributes redirectAttributes) {

		var modelView = new ModelAndView("client/account-details");
		modelView.addObject("clientId", WebUtil.getParticipantId());
		return addAccountToModel(accountId, modelView, redirectAttributes);
	}

	@GetMapping(value = "/{accountId}/statement")
	public ModelAndView accountStatement(@PathVariable String accountId, RedirectAttributes redirectAttributes) {

		var modelView = new ModelAndView("client/account-statement");
		return addAccountToModel(accountId, modelView, redirectAttributes);
	}

	private ModelAndView addAccountToModel(String accountId, ModelAndView modelView,
			RedirectAttributes redirectAttributes) {

		var accountOptional = accountService.getClientAccount(WebUtil.getParticipantId(), accountId);

		// Not found OR not linked to the logged-in participant (the lookup is client-scoped) — send the
		// user back to their accounts list with a toast instead of rendering with a null account (the
		// template's account.mask would 500). "Not found" also avoids revealing that the id belongs to
		// another client. The flash surfaces via the layout's flash→toast bridge.
		if (accountOptional.isEmpty()) {
			redirectAttributes.addFlashAttribute("flashError", "Account not found");
			return new ModelAndView("redirect:/accounts");
		}

		modelView.addObject("account", accountMapper.mapFromDomain(accountOptional.get()));
		return modelView;
	}

}
