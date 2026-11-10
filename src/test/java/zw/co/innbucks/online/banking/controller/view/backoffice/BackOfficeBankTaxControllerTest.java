package zw.co.innbucks.online.banking.controller.view.backoffice;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.domain.dto.TransactionDto;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.online.banking.domain.mapper.TransactionMapper;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BackOfficeBankTaxControllerTest {

	@Mock private ParticipantService   participantService;
	@Mock private ClientAccountService accountService;
	@Mock private ClientAccountMapper  accountMapper;
	@Mock private TransactionService   transactionService;
	@Mock private TransactionMapper    transactionMapper;
	@Mock private SystemSettingService systemSettingService;

	private BackOfficeBankTaxController controller;

	@BeforeEach
	void setUp() {
		controller = new BackOfficeBankTaxController(participantService, accountService, accountMapper,
				transactionService, transactionMapper, systemSettingService);
		MockSecurityContext.setUserWithPermissions(SystemPermission.ZIMRA_TAX_PAY_INITIATE);
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	private void registeredBank() {
		var bank = TestFixtures.participant(AuthType.BASIC);
		bank.setTin("1001129313");
		bank.setTaxpayerName("InnBucks MicroBank Ltd");
		ClientAccount nominated = TestFixtures.clientAccount("1000000001", Currency.USD);
		nominated.setZimraTaxAccount(true);
		ClientAccount dropped = TestFixtures.clientAccount("1000000002", Currency.USD);
		when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(bank));
		when(accountService.getZimraEligibleAccounts(bank.getId())).thenReturn(List.of(nominated, dropped));
		when(accountMapper.mapFromDomainList(List.of(nominated))).thenReturn(List.of());
	}

	@Test
	void theRegistrationPageShowsTheSessionParticipantsOwnRegistration() {
		registeredBank();
		when(transactionService.getOpenBankTaxPayments(TestFixtures.PARTICIPANT_ID)).thenReturn(List.of());

		var page = controller.registration();

		assertThat(page.getViewName()).isEqualTo("backoffice/zimra/tax-registration");
		assertThat(page.getModel()).containsEntry("tin", "1001129313")
				.containsEntry("taxpayerName", "InnBucks MicroBank Ltd")
				.containsKeys("registeredAccounts", "accountBranches", "openPayments", "twoFactorAuthEnabled");
		// Only the NOMINATED accounts are offered back; a de-nominated row stays out of sight.
		verify(accountMapper).mapFromDomainList(any());
	}

	@Test
	void thePayPageOffersOnlyNominatedAccounts() {
		registeredBank();

		var page = controller.newPayment();

		assertThat(page.getViewName()).isEqualTo("backoffice/zimra/tax-payment");
		assertThat(page.getModel()).containsEntry("canRegister", true);
	}

	@Test
	void theListPageSaysWhetherTheViewerMayCapture() {
		MockSecurityContext.setUserWithPermissions(SystemPermission.ZIMRA_TAX_PAY_APPROVE);

		var page = controller.payments();

		assertThat(page.getViewName()).isEqualTo("backoffice/zimra/tax-payments");
		assertThat(page.getModel()).containsEntry("canCapture", false);
	}

	@Test
	void theDetailPageIsTheTransferDetailPagePointedAtThisTree() {
		MockSecurityContext.setUserWithPermissions(SystemPermission.ZIMRA_TAX_PAY_APPROVE);
		var payment = new Transaction();
		when(transactionService.getClientTransaction(TestFixtures.PARTICIPANT_ID, "tx-tax")).thenReturn(Optional.of(payment));
		when(transactionService.isBankTaxPayment(payment)).thenReturn(true);
		when(transactionMapper.mapFromDomain(payment)).thenReturn(new TransactionDto());

		var page = controller.paymentDetails("tx-tax");

		assertThat(page.getViewName()).isEqualTo("backoffice/retail/transaction-details");
		assertThat(page.getModel()).containsEntry("apiBase", "/api/back-office/bank-tax/payments")
				.containsEntry("listUrl", "/back-office/bank-tax/payments")
				.containsEntry("canDecide", true)
				.containsEntry("canCancel", false);
	}

	@Test
	void anOrdinaryTransferAndAnotherDepartmentsPaymentAreSentBackToTheList() {
		var transfer = new Transaction();
		when(transactionService.getClientTransaction(TestFixtures.PARTICIPANT_ID, "tx-transfer")).thenReturn(Optional.of(transfer));
		when(transactionService.isBankTaxPayment(transfer)).thenReturn(false);

		assertThat(controller.paymentDetails("tx-transfer").getViewName())
				.isEqualTo("redirect:/back-office/bank-tax/payments");

		MockSecurityContext.setUserWithPermissions(SystemPermission.ZIMRA_TAX_PAY_INITIATE).setGroupId("dept-finance");
		var theirs = Transaction.builder().groupId("dept-treasury").build();
		when(transactionService.getClientTransaction(TestFixtures.PARTICIPANT_ID, "tx-theirs")).thenReturn(Optional.of(theirs));
		when(transactionService.isBankTaxPayment(theirs)).thenReturn(true);

		assertThat(controller.paymentDetails("tx-theirs").getViewName())
				.isEqualTo("redirect:/back-office/bank-tax/payments");
	}
}
