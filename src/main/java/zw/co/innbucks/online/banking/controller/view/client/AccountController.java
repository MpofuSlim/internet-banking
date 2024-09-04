package zw.co.innbucks.online.banking.controller.view.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.Optional;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/accounts")
public class AccountController {

	protected final ClientAccountService accountService;
	protected final ClientAccountMapper  accountMapper;

	@GetMapping
	public ModelAndView index() {

		var modelView = new ModelAndView("client/accounts");
		var accounts = accountService.getClientAccounts(WebUtil.getParticipantId());
		modelView.addObject("accounts", accountMapper.mapFromDomainList(accounts));
		modelView.addObject("clientId", WebUtil.getParticipantId());
		return modelView;
	}

	@GetMapping(value = "/{accountId}/details")
	public ModelAndView accountDetails(@PathVariable String accountId) {

		var modelView = new ModelAndView("client/account-details");
		modelView.addObject("clientId", WebUtil.getParticipantId());
		addAccountToModel(accountId, modelView);
		return modelView;
	}

	@GetMapping(value = "/{accountId}/statement")
	public ModelAndView accountStatement(@PathVariable String accountId) {

		var modelView = new ModelAndView("client/account-statement");
		addAccountToModel(accountId, modelView);
		return modelView;
	}

	private void addAccountToModel(String accountId, ModelAndView modelView) {
		//get account details
		Optional<ClientAccount> accountOptional = accountService.getClientAccount(WebUtil.getParticipantId(),
				accountId);

		//validate if account is linked to logged in participant
		if (accountOptional.isEmpty()) {
			//todo invalid request, turn around and warn user
		}

		modelView.addObject("account", accountMapper.mapFromDomain(accountOptional.get()));
	}

}
