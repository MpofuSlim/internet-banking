package zw.co.innbucks.online.banking.controller.view.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import zw.co.innbucks.core.model.BankTranType;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.mapper.BeneficiaryMapper;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;
import zw.co.innbucks.online.banking.service.AuthProfileService;
import zw.co.innbucks.online.banking.service.BeneficiaryService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/beneficiaries")
public class ClientBeneficiaryController {

	private final BeneficiaryService    beneficiaryService;
	private final BeneficiaryMapper     beneficiaryMapper;
	private final AuthProfileService    authProfileService;
	private final ClientAccountService  accountService;
	private final ClientFeatureService  clientFeatureService;

	@GetMapping
	public ModelAndView index(RedirectAttributes redirectAttributes) {
		if (!clientFeatureService.isEnabledForCurrentClient(ClientFeature.BENEFICIARIES)) {
			redirectAttributes.addFlashAttribute("flashError", "Beneficiaries are not available on your profile.");
			return new ModelAndView("redirect:/");
		}
		var modelView = new ModelAndView("client/beneficiaries");
		modelView.addObject("clientId", WebUtil.getParticipantId());
		var rtgsBanks = authProfileService.getBanksByTranType(Optional.of(BankTranType.RTGS));
		modelView.addObject("rtgsBanks", rtgsBanks);
		// ZIPIT-eligible banks for ZIPIT beneficiaries — the JS swaps the bank list by selected type.
		modelView.addObject("zipitBanks", authProfileService.getBanksByTranType(Optional.of(BankTranType.ZIPIT)));

		var accounts = accountService.getClientAccounts(WebUtil.getParticipantId(), false);
		var currencies = accounts.stream()
				.map(ClientAccount::getCurrency)
				.filter(Objects::nonNull)
				.distinct()
				.sorted()
				.collect(Collectors.toList());
		modelView.addObject("currencies", currencies);

		return modelView;
	}

	@GetMapping(value = "/{beneficiaryId}")
	public ModelAndView beneficiaryDetails(@PathVariable String beneficiaryId,
	                                       RedirectAttributes redirectAttributes) {
		var beneficiaryOptional = beneficiaryService.getClientBeneficiary(
				WebUtil.getParticipantId(), beneficiaryId);

		if (beneficiaryOptional.isEmpty()) {
			redirectAttributes.addFlashAttribute("flashError", "Beneficiary not found");
			return new ModelAndView("redirect:/beneficiaries");
		}

		var beneficiaryDto = beneficiaryMapper.mapFromDomain(beneficiaryOptional.get());
		var modelView = new ModelAndView("client/beneficiary-details");
		modelView.addObject("beneficiary", beneficiaryDto);

		return modelView;
	}
}
