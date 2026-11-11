package zw.co.innbucks.online.banking.controller.view.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeTransactionKind;
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.online.banking.domain.mapper.TransactionMapper;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.List;

/**
 * Pages for the bank's own ZIMRA tax. The registrant is the back-office participant the user is signed
 * in to, so everything shown here is read off the session participant: there is no client to pick.
 */
@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/back-office/zimra")
public class BackOfficeBankTaxController {

	private final ParticipantService   participantService;
	private final ClientAccountService accountService;
	private final ClientAccountMapper  accountMapper;
	private final TransactionService   transactionService;
	private final TransactionMapper    transactionMapper;
	private final SystemSettingService systemSettingService;

	@GetMapping("/registration")
	public ModelAndView registration() {

		var modelView = new ModelAndView("backoffice/zimra/tax-registration");
		addRegistration(modelView);
		// The branch a general-ledger account posts in: the same list the transfer capture offers.
		modelView.addObject("accountBranches", systemSettingService.getAccountBranches());
		// So the confirm step can warn about payments still waiting on an account being dropped.
		modelView.addObject("openPayments", transactionMapper.mapFromDomainList(
				transactionService.getOpenBankTaxPayments(WebUtil.getParticipantId())));
		return modelView;
	}

	@GetMapping("/domestic")
	public ModelAndView newPayment() {

		var modelView = new ModelAndView("backoffice/zimra/tax-payment");
		addRegistration(modelView);
		return modelView;
	}

	// No list and no detail page here: a bank tax payment is listed on the back-office Transactions
	// history and opened at /back-office/transactions/{id}, like every other back-office transaction.

	private void addRegistration(ModelAndView modelView) {

		var participant = participantService.get(WebUtil.getParticipantId()).orElse(null);
		List<ClientAccount> nominated = participant == null ? List.of()
				: accountService.getZimraEligibleAccounts(participant.getId()).stream()
						.filter(ClientAccount::isZimraTaxAccount)
						.toList();

		modelView.addObject("tin", participant == null ? null : participant.getTin());
		modelView.addObject("taxpayerName", participant == null ? null : participant.getTaxpayerName());
		modelView.addObject("twoFactorAuthEnabled", participant != null && participant.isTwoFactorAuthEnabled());
		modelView.addObject("registeredAccounts", accountMapper.mapFromDomainList(nominated));
		modelView.addObject("canRegister", BackOfficeTransactionKind.BANK_TAX.mayInitiate());
	}
}
