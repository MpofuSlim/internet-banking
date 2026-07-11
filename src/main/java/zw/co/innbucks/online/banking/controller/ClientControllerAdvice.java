package zw.co.innbucks.online.banking.controller;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.online.banking.repository.ClientAccountRepository;
import zw.co.innbucks.online.banking.repository.ParticipantRepository;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.Map;
import java.util.stream.Collectors;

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
	private ClientFeatureService clientFeatureService;

	@Autowired
	private ParticipantRepository participantRepository;

	// Exposes the ZIPIT rollout flag to client templates so the sidebar link appears only where the
	// feature is live. It's a runtime system setting (toggle from admin System Settings, no restart);
	// the /transfer/zipit view + initiation validation enforce the same flag server-side.
	@ModelAttribute("zipitEnabled")
	public boolean zipitEnabled() {
		return systemSettingService.isFeatureEnabled(SystemSettingService.ZIPIT_ENABLED_KEY);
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

	/**
	 * Which client features this client may use, keyed by feature name — the nav reads it as
	 * {@code ${clientFeatures.BATCH_PAYMENTS}}. Resolved once per request rather than per menu entry,
	 * and from the same service the service-layer guards call, so a hidden link and a refused POST can
	 * never disagree. Resolving on the participant (not the principal) keeps live sessions valid when a
	 * back office toggle lands mid-session — the next page render simply picks it up.
	 */
	@ModelAttribute("clientFeatures")
	public Map<String, Boolean> clientFeatures() {
		var auth = SecurityContextHolder.getContext().getAuthentication();
		if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser user)) return Map.of();

		// The advice is registered against the whole controller tree, so this runs ahead of EVERY handler —
		// back office pages, admin pages and every REST/datatable call included. Only client views read the
		// map, so resolve it for client users alone rather than paying three queries on all of them.
		if (!WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT))) return Map.of();

		var participant = participantRepository.findById(user.getParticipantId()).orElse(null);

		return clientFeatureService.resolveAll(participant).entrySet().stream()
				.collect(Collectors.toMap(entry -> entry.getKey().name(), Map.Entry::getValue));
	}

}
