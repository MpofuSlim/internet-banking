package zw.co.innbucks.online.banking.controller.view.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.annotation.Secured;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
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

	protected final ClientAccountMapper  accountMapper;
	protected final ClientAccountService accountService;
	protected final ParticipantService   participantService;
	protected final ServiceConfig        serviceConfig;

	@GetMapping(value = "airtime")
	public ModelAndView getAirtime() {

		return getModelView("Airtime");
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
