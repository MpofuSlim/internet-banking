package zw.co.innbucks.online.banking.controller;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.online.banking.repository.ClientAccountRepository;
import zw.co.innbucks.online.banking.service.ClientAccountService;

@ControllerAdvice(basePackages = {
		"zw.co.innbucks.online.banking.controller.view.client",
		"zw.co.innbucks.online.banking.controller"
})
public class ClientControllerAdvice {

	@Autowired
	private ClientAccountService clientAccountService;

	@Autowired
	private ClientAccountRepository clientAccountRepository;

	@ModelAttribute("hasReadOnlyAccounts")
	public boolean hasReadOnlyAccounts() {
		var auth = SecurityContextHolder.getContext().getAuthentication();
		if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser user)) return false;
		return clientAccountService.hasReadOnlyAccounts(user.getParticipantId());
	}

	@ModelAttribute("hasZimraAccounts")
	public boolean hasZimraAccounts() {
		var auth = SecurityContextHolder.getContext().getAuthentication();
		if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser user)) return false;
		return !clientAccountRepository.findAllByParticipantIdAndZimraTaxAccountTrue(user.getParticipantId()).isEmpty();
	}

}
