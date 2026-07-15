package zw.co.innbucks.online.banking.controller;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.online.banking.repository.ClientAccountRepository;
import zw.co.innbucks.online.banking.repository.UserProfileAccessRepository;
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

	@Autowired
	private UserProfileAccessRepository userParticipantLinkRepository;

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

	// Multi-profile access. Gates the topbar profile switcher and the My Profiles nav item; the switch
	// and per-profile summary endpoints re-check the same flag server-side, so this only ever hides UI —
	// it is not the security control.
	@ModelAttribute("multiProfileAccessEnabled")
	public boolean multiProfileAccessEnabled() {
		return systemSettingService.isFeatureEnabled(SystemSettingService.MULTI_PROFILE_ACCESS_ENABLED_KEY);
	}

	// Whether this user actually has somewhere to switch to. Without it the "My Profiles" nav item would
	// appear for every client once the flag is on and simply bounce single-profile users back to the
	// dashboard. A count, not a fetch: it runs on every client page and the usual answer is zero.
	@ModelAttribute("hasMultipleProfiles")
	public boolean hasMultipleProfiles() {
		var auth = SecurityContextHolder.getContext().getAuthentication();
		if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser user)) return false;
		if (!systemSettingService.isFeatureEnabled(SystemSettingService.MULTI_PROFILE_ACCESS_ENABLED_KEY)) return false;
		return userParticipantLinkRepository.countAllByUserIdAndActiveTrue(user.getId()) > 0;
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
