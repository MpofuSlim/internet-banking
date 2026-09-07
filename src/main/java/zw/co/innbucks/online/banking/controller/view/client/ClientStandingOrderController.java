package zw.co.innbucks.online.banking.controller.view.client;

import lombok.RequiredArgsConstructor;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import zw.co.innbucks.core.model.BankTranType;
import zw.co.innbucks.online.banking.domain.mapper.StandingOrderMapper;
import zw.co.innbucks.online.banking.service.AuthProfileService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.StandingOrderService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.Optional;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/standing-orders")
public class ClientStandingOrderController {

	private final StandingOrderService standingOrderService;
	private final StandingOrderMapper  standingOrderMapper;
	private final AuthProfileService   authProfileService;
	private final ClientAccountService clientAccountService;
	protected final ClientFeatureService clientFeatureService;
	protected final SystemSettingService systemSettingService;

	@GetMapping
	public ModelAndView index(RedirectAttributes redirectAttributes) {

		// Hiding the nav link does not stop direct navigation. Without this the client could fill in the
		// whole form and only be refused on submit, losing the work. Mirrors the ZIPIT flag guard.
		if (!clientFeatureService.isEnabledForCurrentClient(ClientFeature.STANDING_ORDERS)) {
			return featureOff(redirectAttributes);
		}

		var modelView = new ModelAndView("client/standing-orders");
		modelView.addObject("clientId", WebUtil.getParticipantId());
		return modelView;
	}

	@GetMapping(value = "/new")
	public ModelAndView newOrder(RedirectAttributes redirectAttributes) {

		// Same guard as index(): this is the FORM, so reaching it with the feature off is precisely the
		// "fill everything in, then get refused on submit" case. The service refuses the save either way —
		// this just stops the wasted work.
		if (!clientFeatureService.isEnabledForCurrentClient(ClientFeature.STANDING_ORDERS)) {
			return featureOff(redirectAttributes);
		}

		var modelView = new ModelAndView("client/standing-order-form");
		modelView.addObject("clientId", WebUtil.getParticipantId());

		var rtgsBanks = authProfileService.getBanksByTranType(Optional.of(BankTranType.RTGS));
		modelView.addObject("rtgsBanks", rtgsBanks);
		// The mandate caps are runtime settings; the form's own limits must say the same as the server
		modelView.addObject("maxOccurrences", systemSettingService.getStandingOrderMaxOccurrences());
		modelView.addObject("maxMonths", systemSettingService.getStandingOrderMaxMonths());
		// ZIPIT-eligible banks for ZIPIT standing orders — the form swaps the bank list by selected type.
		modelView.addObject("zipitBanks", authProfileService.getBanksByTranType(Optional.of(BankTranType.ZIPIT)));

		var accounts = clientAccountService.getClientAccounts(WebUtil.getParticipantId(), true);
		modelView.addObject("accounts", accounts);

		return modelView;
	}

	@GetMapping(value = "/{orderId}")
	public ModelAndView details(@PathVariable String orderId,
	                            RedirectAttributes redirectAttributes) {

		var orderOptional = standingOrderService.getClientStandingOrder(
				WebUtil.getParticipantId(), orderId);

		if (orderOptional.isEmpty()) {
			redirectAttributes.addFlashAttribute("flashError", "Standing order not found");
			return new ModelAndView("redirect:/standing-orders");
		}

		var dto = standingOrderMapper.mapFromDomain(orderOptional.get());
		dto.setExecutionSummary(standingOrderService.getExecutionSummary(
				WebUtil.getParticipantId(), orderId));

		var modelView = new ModelAndView("client/standing-order-details");
		modelView.addObject("standingOrder", dto);
		return modelView;
	}

	/** A withdrawn feature reached by direct URL: send them home with a toast rather than a silent bounce.
	 *  Matches the other feature-off guards — "flashError" is the key the layout bridges to the toaster. */
	private ModelAndView featureOff(RedirectAttributes redirectAttributes) {

		redirectAttributes.addFlashAttribute("flashError", "Standing orders are not available on your profile.");
		return new ModelAndView("redirect:/");
	}
}
