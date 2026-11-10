package zw.co.innbucks.online.banking.controller.view.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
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
@RequestMapping(path = "/back-office/bank-tax")
public class BackOfficeBankTaxController {

	static final String API_BASE = "/api/back-office/bank-tax/payments";
	static final String LIST_URL = "/back-office/bank-tax/payments";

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

	@GetMapping("/payments/new")
	public ModelAndView newPayment() {

		var modelView = new ModelAndView("backoffice/zimra/tax-payment");
		addRegistration(modelView);
		return modelView;
	}

	@GetMapping("/payments")
	public ModelAndView payments() {

		var modelView = new ModelAndView("backoffice/zimra/tax-payments");
		modelView.addObject("canCapture", holds(SystemPermission.ZIMRA_TAX_PAY_INITIATE));
		return modelView;
	}

	/** The transfer detail page, pointed at this tree's endpoints: one page for every transaction. */
	@GetMapping("/payments/{transactionId}")
	public ModelAndView paymentDetails(@PathVariable String transactionId) {

		var payment = transactionService.getClientTransaction(WebUtil.getParticipantId(), transactionId)
				.filter(transactionService::isBankTaxPayment)
				.filter(transaction -> WebUtil.hasGroupAccess(transaction.getGroupId()));

		// An ordinary transfer and another department's payment are both simply not here.
		if (payment.isEmpty()) {
			return new ModelAndView("redirect:" + LIST_URL);
		}

		var modelView = new ModelAndView("backoffice/retail/transaction-details");
		modelView.addObject("transaction", transactionMapper.mapFromDomain(payment.get()));
		modelView.addObject("apiBase", API_BASE);
		modelView.addObject("listUrl", LIST_URL);
		modelView.addObject("listLabel", "Back to Tax Payments");
		// A button whose POST would answer Access denied is not shown: the page is readable by either
		// half of the pair, but each half can only do its own half.
		modelView.addObject("canDecide", holds(SystemPermission.ZIMRA_TAX_PAY_APPROVE));
		modelView.addObject("canCancel", holds(SystemPermission.ZIMRA_TAX_PAY_INITIATE));
		return modelView;
	}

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
		modelView.addObject("canRegister", holds(SystemPermission.ZIMRA_TAX_PAY_INITIATE));
	}

	private static boolean holds(SystemPermission permission) {

		return WebUtil.hasPermission(String.valueOf(permission))
				|| WebUtil.hasPermission(String.valueOf(SystemPermission.ROLE_ADMIN));
	}
}
