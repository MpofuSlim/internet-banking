package zw.co.innbucks.online.banking.controller.view.client;

import lombok.RequiredArgsConstructor;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.annotation.Secured;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.online.banking.repository.ClientAccountRepository;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/payment/")
@Secured("ROLE_CLIENT_INITIATE_TRANSACTION")
public class ClientPaymentController {

	protected final ClientAccountMapper     accountMapper;
	protected final ClientAccountService    accountService;
	protected final ClientAccountRepository accountRepository;
	protected final ParticipantService      participantService;
	protected final ServiceConfig           serviceConfig;
	protected final ClientFeatureService clientFeatureService;

	@GetMapping(value = "airtime")
	public ModelAndView getAirtime() {

		// Hiding the nav link does not stop direct navigation. Without this the client could fill in the
		// whole form and only be refused on submit, losing the work. Mirrors the ZIPIT flag guard.
		if (!clientFeatureService.isEnabledForCurrentClient(ClientFeature.UTILITY_PAYMENTS)) {
			return new ModelAndView("redirect:/");
		}


		return getModelView("Airtime");
	}

	@GetMapping(value = "zimra/domestic")
	public ModelAndView getZimraDomestic() {

		// Hiding the nav link does not stop direct navigation. Without this the client could fill in the
		// whole form and only be refused on submit, losing the work. Mirrors the ZIPIT flag guard.
		if (!clientFeatureService.isEnabledForCurrentClient(ClientFeature.UTILITY_PAYMENTS)) {
			return new ModelAndView("redirect:/");
		}


		var modelView = getUtilityPaymentModelView();
		modelView.addObject("paymentTitle", "ZIMRA Domestic Tax");
		modelView.addObject("provider", "ZIMRA");
		modelView.addObject("providerProduct", "DOMESTIC_TAX");
		modelView.addObject("identifierLabel", "TIN Number");
		modelView.addObject("identifierPlaceholder", "e.g. 1001129313");
		modelView.addObject("identifierHelperText", "Tax Identification Number assigned by ZIMRA");
		modelView.addObject("amountLocked", false);

		var participant = participantService.get(WebUtil.getParticipantId()).orElse(null);
		if (participant == null) return new ModelAndView("redirect:/accounts/");

		modelView.addObject("identifierValue", participant.getTin());
		modelView.addObject("identifierReadonly", participant.getTin() != null);

		// Only ZIMRA-registered accounts
		var accounts = accountRepository.findAllByParticipantIdAndZimraTaxAccountTrue(participant.getId())
				.stream()
				.filter(a -> !"WALLET".equalsIgnoreCase(a.getAccountType()))
				.toList();
		modelView.addObject("accounts", accountMapper.mapFromDomainList(accounts));

		return modelView;
	}

	@GetMapping(value = "zimra/customs")
	public ModelAndView getZimraCustoms() {

		// Hiding the nav link does not stop direct navigation. Without this the client could fill in the
		// whole form and only be refused on submit, losing the work. Mirrors the ZIPIT flag guard.
		if (!clientFeatureService.isEnabledForCurrentClient(ClientFeature.UTILITY_PAYMENTS)) {
			return new ModelAndView("redirect:/");
		}


		var modelView = getUtilityPaymentModelView();
		modelView.addObject("paymentTitle", "ZIMRA Customs Duty");
		modelView.addObject("provider", "ZIMRA");
		modelView.addObject("providerProduct", "CUSTOMS_DUTY");
		modelView.addObject("identifierLabel", "Assessment Number");
		modelView.addObject("identifierPlaceholder", "e.g. C237-ZWBB-2026");
		modelView.addObject("identifierHelperText", "Customs assessment number from ZIMRA");
		modelView.addObject("identifierPattern", "^[A-Za-z]+\\d+-[A-Za-z]+-\\d+$");
		modelView.addObject("identifierFeedback", "Assessment number must be in the format C237-ZWBB-2026");
		modelView.addObject("amountLocked", true);
		modelView.addObject("identifierValue", null);
		modelView.addObject("identifierReadonly", false);

		var participant = participantService.get(WebUtil.getParticipantId()).orElse(null);
		if (participant == null) return new ModelAndView("redirect:/accounts/");

		// Any account can pay customs (excluding read-only)
		var accounts = accountService.getClientAccounts(participant.getId(), true)
				.stream()
				.filter(a -> !a.isReadOnlyAccount())
				.toList();
		modelView.addObject("accounts", accountMapper.mapFromDomainList(accounts));

		return modelView;
	}

	private ModelAndView getUtilityPaymentModelView() {

		var modelView = new ModelAndView("client/utility-payment");

		var participantOptional = participantService.get(WebUtil.getParticipantId());
		if (participantOptional.isEmpty()) return modelView;

		var participant = participantOptional.get();
		modelView.addObject("clientId", participant.getId());
		modelView.addObject("authType", participant.getAuthType());

		return modelView;
	}

	private ModelAndView getModelView(String paymentType) {

		var modelView = new ModelAndView("client/payment");
		modelView.addObject("paymentType", paymentType);

		var participantOptional = participantService.get(WebUtil.getParticipantId());

		if (participantOptional.isEmpty()) {
			return new ModelAndView("redirect:/accounts/");
		}

		var participant = participantOptional.get();
		modelView.addObject("clientId", participant.getId());
		modelView.addObject("authType", participant.getAuthType());
		modelView.addObject("userMsisdn", WebUtil.getCurrentUser().getMsisdn());

		var allowedCurrencies = serviceConfig.getPaymentAllowedCurrencies()
				.stream()
				.map(Currency::valueOf)
				.collect(Collectors.toSet());
		var accounts = accountService.getClientAccounts(participant.getId(), true)
				.stream()
				.filter(a -> !"WALLET".equalsIgnoreCase(a.getAccountType()))
				.filter(a -> a.getCurrency() != null && allowedCurrencies.contains(a.getCurrency()))
				.toList();
		modelView.addObject("accounts", accountMapper.mapFromDomainList(accounts));
		modelView.addObject("airtimeProducts", serviceConfig.getAirtimeProducts());

		return modelView;
	}
}
