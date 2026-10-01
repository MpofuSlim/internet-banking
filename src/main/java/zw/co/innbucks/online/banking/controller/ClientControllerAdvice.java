package zw.co.innbucks.online.banking.controller;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.online.banking.repository.ParticipantRepository;
import zw.co.innbucks.online.banking.repository.UserProfileAccessRepository;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingFacilityService;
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
	private ClientFeatureService clientFeatureService;

	@Autowired
	private ParticipantRepository participantRepository;

	@Autowired
	private InvoiceDiscountingFacilityService facilityService;

	@Autowired
	private UserProfileAccessRepository userParticipantLinkRepository;

	// Multi-profile access is a client feature governed by the user's HOME company type (the participant
	// that owns them), NOT their currently-active profile — resolving on the active one would make the
	// switcher vanish the moment a corporate user switched into an individual profile whose type has the
	// feature off, trapping them there. Gates the topbar switcher and My Profiles; the switch and
	// per-profile endpoints re-check the same feature server-side, so this only ever hides UI.
	@ModelAttribute("multiProfileAccessEnabled")
	public boolean multiProfileAccessEnabled() {
		var auth = SecurityContextHolder.getContext().getAuthentication();
		if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser user)) return false;
		return clientFeatureService.isEnabled(ClientFeature.MULTI_PROFILE_ACCESS, user.getHomeParticipantId());
	}

	// Whether this user actually has somewhere to switch to. Without it the "My Profiles" nav item would
	// appear for every client once the feature is on and simply bounce single-profile users back to the
	// dashboard. A count, not a fetch: it runs on every client page and the usual answer is zero.
	@ModelAttribute("hasMultipleProfiles")
	public boolean hasMultipleProfiles() {
		var auth = SecurityContextHolder.getContext().getAuthentication();
		if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser user)) return false;
		if (!clientFeatureService.isEnabled(ClientFeature.MULTI_PROFILE_ACCESS, user.getHomeParticipantId())) return false;
		return userParticipantLinkRepository.countAllByUserIdAndActiveTrue(user.getId()) > 0;
	}

	// Whether any account can source a cash request — read-only custodial, or full-access USD when
	// ClientFeature.USD_CASH_REQUESTS is on. Gates the Service Requests / Cash Batches sidebar links;
	// the initiation gate applies the same rule server-side, so hiding here is presentation only.
	@ModelAttribute("hasCashRequestAccounts")
	public boolean hasCashRequestAccounts() {
		var auth = SecurityContextHolder.getContext().getAuthentication();
		if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser user)) return false;
		return clientAccountService.hasCashRequestAccounts(user.getParticipantId());
	}

	// Whether this client is enabled as a discounting supplier. Gates the Invoice Discounting nav entry,
	// which sits behind BOTH this and ClientFeature.INVOICE_DISCOUNTING — the same two layers the page
	// guard applies, so a visible link and a reachable page can never disagree. Read from the facility
	// rather than the principal on purpose: the principal is built at login, and the credit team enabling
	// a supplier mid-session must not leave that client staring at a menu with no way in until they next
	// sign out. Hiding is presentation only; ClientInvoiceDiscountingController refuses regardless.
	@ModelAttribute("isInvoiceDiscountingSupplier")
	public boolean isInvoiceDiscountingSupplier() {
		var auth = SecurityContextHolder.getContext().getAuthentication();
		if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser user)) return false;
		if (!WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT))) return false;
		return facilityService.isSupplierEnabled(user.getParticipantId());
	}

	/**
	 * The debtor-side twin of the above: shows the anchor its "Supplier Invoices" entry. Same live read,
	 * AND only for a user who may act there — the pages are for the people who confirm, so a user who
	 * cannot has nothing to do on them (business, 2026-09-17). The controllers refuse regardless.
	 */
	@ModelAttribute("isInvoiceDiscountingDebtor")
	public boolean isInvoiceDiscountingDebtor() {
		var auth = SecurityContextHolder.getContext().getAuthentication();
		if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser user)) return false;
		if (!canConfirmInvoices()) return false;
		return facilityService.isDebtorEnabled(user.getParticipantId());
	}

	/**
	 * Who may confirm a supplier's invoice at the anchor: the company's transaction approvers, or a
	 * holder of the narrower CONFIRM_INVOICE — the same rule the approval engine applies
	 * ({@code AuthorizationServiceImpl.isClientApprover}). Shared by the menu and both confirmation
	 * controllers so the link and the page can never disagree.
	 */
	public static boolean canConfirmInvoices() {
		return WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT))
				&& (WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION))
						|| WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT_CONFIRM_INVOICE)));
	}

	/**
	 * Two attributes from ONE participant load, so a second per-page query is never paid:
	 *
	 * <p>{@code clientFeatures} — which client features this client may use, keyed by feature name; the nav
	 * reads it as {@code ${clientFeatures.BATCH_PAYMENTS}}. Resolved once per request rather than per menu
	 * entry, and from the same service the service-layer guards call, so a hidden link and a refused POST
	 * can never disagree. Resolving on the participant (not the principal) keeps live sessions valid when a
	 * back office toggle lands mid-session — the next page render simply picks it up.
	 *
	 * <p>{@code canManageZimraRegistration} — whether this user may nominate the company's ZIMRA tax
	 * accounts: the feature on, a corporate, and the initiate permission. The nav entry, the domestic-tax
	 * empty state and the page guard all read this ONE rule, so a link never leads to a refusal and a
	 * refusal never hides behind a missing link.
	 */
	@ModelAttribute
	public void clientContext(Model model) {
		model.addAttribute("clientFeatures", Map.<String, Boolean>of());
		model.addAttribute("canManageZimraRegistration", false);

		var auth = SecurityContextHolder.getContext().getAuthentication();
		if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser user)) return;

		// The advice is registered against the whole controller tree, so this runs ahead of EVERY handler —
		// back office pages, admin pages and every REST/datatable call included. Only client views read the
		// map, so resolve it for client users alone rather than paying three queries on all of them.
		if (!WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT))) return;

		var participant = participantRepository.findById(user.getParticipantId()).orElse(null);

		var features = clientFeatureService.resolveAll(participant);
		model.addAttribute("clientFeatures", features.entrySet().stream()
				.collect(Collectors.toMap(entry -> entry.getKey().name(), Map.Entry::getValue)));

		model.addAttribute("canManageZimraRegistration",
				Boolean.TRUE.equals(features.get(ClientFeature.ZIMRA_DOMESTIC_TAX))
						&& participant != null && ParticipantType.CORPORATE == participant.getParticipantType()
						&& WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION)));
	}

}
