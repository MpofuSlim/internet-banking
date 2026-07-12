package zw.co.innbucks.online.banking.controller;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.online.banking.repository.ClientAccountRepository;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.SystemSettingService;

@ControllerAdvice(basePackages = {
		"zw.co.innbucks.online.banking.controller.view.client",
		"zw.co.innbucks.online.banking.controller"
})
public class ClientControllerAdvice {

	@Autowired
	private ClientAccountService clientAccountService;

	@Autowired
	private ClientAccountRepository clientAccountRepository;

	@Autowired
	private SystemSettingService systemSettingService;

	// Exposes the ZIPIT rollout flag to client templates so the sidebar link appears only where the
	// feature is live. It's a runtime system setting (toggle from admin System Settings, no restart);
	// the /transfer/zipit view + initiation validation enforce the same flag server-side.
	@ModelAttribute("zipitEnabled")
	public boolean zipitEnabled() {
		return systemSettingService.isFeatureEnabled(SystemSettingService.ZIPIT_ENABLED_KEY);
	}

	// Same idiom for the Telegraphic Transfer rollout flag — the sidebar link appears only where the
	// feature is live; the /transfer/telegraphic view + initiation validation enforce it server-side.
	@ModelAttribute("telegraphicTransferEnabled")
	public boolean telegraphicTransferEnabled() {
		return systemSettingService.isFeatureEnabled(SystemSettingService.TELEGRAPHIC_TRANSFER_ENABLED_KEY);
	}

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
