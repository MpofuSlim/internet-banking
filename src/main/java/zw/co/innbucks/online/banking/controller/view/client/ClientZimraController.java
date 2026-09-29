package zw.co.innbucks.online.banking.controller.view.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.util.WebUtil;

/**
 * The ZIMRA tax accounts page. Deliberately NOT under {@code ClientPaymentController}'s class-level
 * {@code @Secured}: a non-initiator reaching this page is sent home with a toast, not shown a 403. The
 * three guards are the SAME rule the nav entry and the domestic-tax empty state read
 * ({@code canManageZimraRegistration}), so a link never leads to a refusal.
 */
@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/payment/zimra/registration")
public class ClientZimraController {

	private static final String FEATURE_LABEL = "ZIMRA tax registration";

	private final ClientAccountMapper  accountMapper;
	private final ClientAccountService accountService;
	private final ParticipantService   participantService;
	private final ClientFeatureService clientFeatureService;

	@GetMapping
	public ModelAndView registration(RedirectAttributes redirectAttributes) {

		if (!clientFeatureService.isEnabledForCurrentClient(ClientFeature.ZIMRA_DOMESTIC_TAX)) {
			return home(redirectAttributes);
		}

		var participant = participantService.get(WebUtil.getParticipantId()).orElse(null);
		if (participant == null || ParticipantType.CORPORATE != participant.getParticipantType()) {
			return home(redirectAttributes);
		}
		if (!WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION))) {
			return home(redirectAttributes);
		}

		var modelView = new ModelAndView("client/zimra-registration");
		modelView.addObject("clientId", participant.getId());
		modelView.addObject("tin", participant.getTin());
		modelView.addObject("taxpayerName", participant.getTaxpayerName());
		modelView.addObject("twoFactorAuthEnabled", participant.isTwoFactorAuthEnabled());

		// The pickable set, with the current registration pre-selected: the same filter the service
		// enforces, so nothing offered here can be refused on save.
		var eligible = accountService.getZimraEligibleAccounts(participant.getId());
		modelView.addObject("accounts", accountMapper.mapFromDomainList(eligible));
		modelView.addObject("registeredAccounts", accountMapper.mapFromDomainList(
				eligible.stream().filter(ClientAccount::isZimraTaxAccount).toList()));

		return modelView;
	}

	/** Feature off, wrong client type or no initiate permission: home with a toast, never a wall. */
	private static ModelAndView home(RedirectAttributes redirectAttributes) {

		redirectAttributes.addFlashAttribute("flashError", FEATURE_LABEL + " is not available on your profile.");
		return new ModelAndView("redirect:/");
	}
}
