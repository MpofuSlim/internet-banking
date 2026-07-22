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
import zw.co.innbucks.core.model.BankTranType;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.enums.BeneficiaryType;
import zw.co.innbucks.online.banking.domain.mapper.BeneficiaryMapper;
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.online.banking.service.AuthProfileService;
import zw.co.innbucks.online.banking.service.BeneficiaryService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.Objects;
import java.util.Optional;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/transfer/")
@Secured("ROLE_CLIENT_INITIATE_TRANSACTION")
public class ClientTransferController {

	protected final ClientAccountMapper  accountMapper;
	protected final ClientAccountService accountService;
	protected final ParticipantService   participantService;
	protected final AuthProfileService   authProfileService;
	protected final BeneficiaryService   beneficiaryService;
	protected final BeneficiaryMapper    beneficiaryMapper;
	protected final ServiceConfig        serviceConfig;
	protected final SystemSettingService systemSettingService;
	protected final ClientFeatureService clientFeatureService;

	@GetMapping(value = "internal")
	public ModelAndView getInternalTransfer() {

		return getModelView("Internal");
	}

	@GetMapping(value = "rtgs")
	public ModelAndView getRtgsTransfer() {

		var modelView = getModelView("RTGS");
		var rtgsBanks = authProfileService.getBanksByTranType(Optional.of(BankTranType.RTGS));
		modelView.addObject("banks", rtgsBanks);
		return modelView;
	}

	@GetMapping(value = "own")
	public ModelAndView getOwnTransfer() {

		return getModelView("Own Account");
	}

	@GetMapping(value = "zipit")
	public ModelAndView getZipitTransfer() {

		// ZIPIT rolls out behind a flag — when off, the sidebar link is hidden; this guards direct
		// navigation so the page can't be reached before the feature is live in this environment.
		if (!systemSettingService.isFeatureEnabled(SystemSettingService.ZIPIT_ENABLED_KEY)) {
			return new ModelAndView("redirect:/");
		}

		var modelView = getModelView("ZIPIT");
		var zipitBanks = authProfileService.getBanksByTranType(Optional.of(BankTranType.ZIPIT));
		modelView.addObject("banks", zipitBanks);
		return modelView;
	}

	@GetMapping(value = "telegraphic")
	public ModelAndView getTelegraphicTransfer() {

		// Telegraphic Transfer rolls out behind a flag — when off, the sidebar link is hidden; this guards
		// direct navigation so the page can't be reached before the feature is live in this environment.
		if (!systemSettingService.isFeatureEnabled(SystemSettingService.TELEGRAPHIC_TRANSFER_ENABLED_KEY)) {
			return new ModelAndView("redirect:/");
		}

		// Two distinct gates: the system setting above is the environment-wide rollout; this one is the
		// per-client-type feature matrix (individuals don't get telegraphic transfers). Hiding the nav link
		// does not stop direct navigation — without this the client could fill in the whole form and only
		// be refused on submit, losing the work.
		if (!clientFeatureService.isEnabledForCurrentClient(ClientFeature.TELEGRAPHIC_TRANSFER)) {
			return new ModelAndView("redirect:/");
		}

		var modelView = getModelView("Telegraphic");
		modelView.addObject("telegraphicTransferSupportedCurrencies", serviceConfig.getTelegraphicTransferSupportedCurrencies());
		// Purpose-code dropdown renders only once the business supplies the list
		modelView.addObject("telegraphicTransferPurposeCodes", serviceConfig.getTelegraphicTransferPurposeCodes());
		return modelView;
	}

	private ModelAndView getModelView(String transferType) {

		var modelView = new ModelAndView("client/transfer");
		modelView.addObject("transferType", transferType);
		var participantOptional = participantService.get(WebUtil.getParticipantId());

		if (participantOptional.isEmpty()) {
			//todo redirect
		}

		var participant = participantOptional.get();
		modelView.addObject("clientId", participant.getId());
		modelView.addObject("authType", participant.getAuthType());
		var accounts = accountService.getClientAccounts(participant.getId(), true);
		// RTGS, telegraphic and ZIPIT transfers settle bank-to-bank, so they must debit a bank account —
		// exclude wallet accounts as a source (server-side belt to the JS filter and initiate-time validation).
		if ("Telegraphic".equals(transferType) || "RTGS".equals(transferType) || "ZIPIT".equals(transferType)) {
			accounts = accounts.stream()
					.filter(a -> !"WALLET".equalsIgnoreCase(a.getAccountType()))
					.toList();
		}
		modelView.addObject("accounts", accountMapper.mapFromDomainList(accounts));

		// Load saved beneficiaries for INTERNAL, RTGS and ZIPIT transfers
		if ("Internal".equals(transferType) || "RTGS".equals(transferType) || "ZIPIT".equals(transferType)) {
			BeneficiaryType beneficiaryType = switch (transferType) {
				case "RTGS" -> BeneficiaryType.RTGS_TRANSFER;
				case "ZIPIT" -> BeneficiaryType.ZIPIT_TRANSFER;
				default -> BeneficiaryType.INTERNAL_TRANSFER;
			};
			var savedBeneficiaries = beneficiaryService.getActiveBeneficiariesByType(
					participant.getId(), beneficiaryType);
			modelView.addObject("savedBeneficiaries",
					beneficiaryMapper.mapFromDomainList(savedBeneficiaries));
		}

		return modelView;
	}
}
