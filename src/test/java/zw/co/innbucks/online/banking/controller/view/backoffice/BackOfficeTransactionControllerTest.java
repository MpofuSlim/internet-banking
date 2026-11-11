package zw.co.innbucks.online.banking.controller.view.backoffice;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.online.banking.domain.dto.TransactionDto;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeTransactionKind;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.mapper.TransactionMapper;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ONE detail address serves every kind of back-office transaction, and the URL rule admits a holder of
 * any kind's view permission. So the page itself must refuse a row of a kind the viewer may not see,
 * exactly as it refuses a row that does not exist, and must offer only the buttons the viewer's
 * permissions cover for THAT kind.
 */
@ExtendWith(MockitoExtension.class)
class BackOfficeTransactionControllerTest {

	private static final String NOT_FOUND = "redirect:/back-office/transactions";
	private static final String DETAILS   = "backoffice/retail/transaction-details";

	@Mock private TransactionMapper  mapper;
	@Mock private TransactionService transactionService;

	private BackOfficeTransactionController controller;

	@BeforeEach
	void setUp() {
		controller = new BackOfficeTransactionController(mapper, transactionService);
		lenient().when(mapper.mapFromDomain(any())).thenReturn(new TransactionDto());
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	private ModelAndView open(BackOfficeTransactionKind kind) {
		return open(kind, null);
	}

	private ModelAndView open(BackOfficeTransactionKind kind, String groupId) {
		var transaction = Transaction.builder().groupId(groupId).build();
		when(transactionService.getClientTransaction(TestFixtures.PARTICIPANT_ID, "tx")).thenReturn(Optional.of(transaction));
		lenient().when(transactionService.backOfficeKindOf(transaction)).thenReturn(kind);
		return controller.transactionDetails("tx");
	}

	@Test
	void aTellerOpeningABankTaxPaymentIsToldItIsNotThere() {
		MockSecurityContext.setUserWithPermissions(SystemPermission.TRANSFER_VIEW, SystemPermission.TRANSFER_INITIATE,
				SystemPermission.TRANSFER_APPROVE);

		assertThat(open(BackOfficeTransactionKind.BANK_TAX).getViewName()).isEqualTo(NOT_FOUND);
		// Nothing about the row is prepared for the page.
		verify(mapper, never()).mapFromDomain(any());
	}

	@Test
	void financeOpeningAnOrdinaryTransferIsToldItIsNotThere() {
		MockSecurityContext.setUserWithPermissions(SystemPermission.ZIMRA_TAX_PAY_INITIATE,
				SystemPermission.ZIMRA_TAX_PAY_APPROVE);

		assertThat(open(BackOfficeTransactionKind.TRANSFER).getViewName()).isEqualTo(NOT_FOUND);
		verify(mapper, never()).mapFromDomain(any());
	}

	@Test
	void aRefusedKindAnswersExactlyLikeAMissingRow() {
		MockSecurityContext.setUserWithPermissions(SystemPermission.TRANSFER_VIEW);
		when(transactionService.getClientTransaction(TestFixtures.PARTICIPANT_ID, "missing")).thenReturn(Optional.empty());

		var missing = controller.transactionDetails("missing");
		var refused = open(BackOfficeTransactionKind.BANK_TAX);

		assertThat(refused.getViewName()).isEqualTo(missing.getViewName());
		assertThat(refused.getModel()).isEqualTo(missing.getModel());
	}

	@Test
	void theRowIsLoadedForTheSessionParticipantOnly() {
		MockSecurityContext.setUserWithPermissions(SystemPermission.TRANSFER_VIEW);

		open(BackOfficeTransactionKind.TRANSFER);

		// Never the unscoped read: another participant's transaction is not a back-office transaction.
		verify(transactionService, never()).get(any());
	}

	@Test
	void aHolderOfBothOpensBothAndAnAdministratorToo() {
		MockSecurityContext.setUserWithPermissions(SystemPermission.TRANSFER_VIEW, SystemPermission.ZIMRA_TAX_PAY_APPROVE);
		assertThat(open(BackOfficeTransactionKind.TRANSFER).getViewName()).isEqualTo(DETAILS);
		assertThat(open(BackOfficeTransactionKind.BANK_TAX).getViewName()).isEqualTo(DETAILS);

		MockSecurityContext.setUserWithPermissions(SystemPermission.ROLE_ADMIN);
		assertThat(open(BackOfficeTransactionKind.TRANSFER).getViewName()).isEqualTo(DETAILS);
		var tax = open(BackOfficeTransactionKind.BANK_TAX);
		assertThat(tax.getViewName()).isEqualTo(DETAILS);
		assertThat(tax.getModel()).containsEntry("canDecide", true).containsEntry("canCancel", true);
	}

	@Test
	void theTaxCheckerIsOfferedApproveOnATaxPaymentAndTheMakerIsNot() {
		MockSecurityContext.setUserWithPermissions(SystemPermission.ZIMRA_TAX_PAY_APPROVE);
		assertThat(open(BackOfficeTransactionKind.BANK_TAX).getModel())
				.containsEntry("apiBase", "/api/back-office/zimra/payments")
				.containsEntry("canDecide", true)
				.containsEntry("canCancel", false);

		MockSecurityContext.setUserWithPermissions(SystemPermission.ZIMRA_TAX_PAY_INITIATE);
		assertThat(open(BackOfficeTransactionKind.BANK_TAX).getModel())
				.containsEntry("canDecide", false)
				.containsEntry("canCancel", true);
	}

	@Test
	void aTransferApproverWhoMayAlsoSeeTaxPaymentsIsNotOfferedApproveOnOne() {
		// Sees the row through the tax maker's permission; TRANSFER_APPROVE decides nothing about it.
		MockSecurityContext.setUserWithPermissions(SystemPermission.TRANSFER_VIEW, SystemPermission.TRANSFER_APPROVE,
				SystemPermission.ZIMRA_TAX_PAY_INITIATE);

		assertThat(open(BackOfficeTransactionKind.BANK_TAX).getModel()).containsEntry("canDecide", false);
		// On a transfer the same person is.
		assertThat(open(BackOfficeTransactionKind.TRANSFER).getModel())
				.containsEntry("apiBase", "/api/back-office/transactions")
				.containsEntry("canDecide", true)
				.containsEntry("canCancel", false);
	}

	@Test
	void anotherDepartmentsTransactionIsToldItIsNotThere() {
		MockSecurityContext.setUserWithPermissions(SystemPermission.TRANSFER_VIEW).setGroupId("dept-operations");

		assertThat(open(BackOfficeTransactionKind.TRANSFER, "dept-treasury").getViewName()).isEqualTo(NOT_FOUND);
		assertThat(open(BackOfficeTransactionKind.TRANSFER, "dept-operations").getViewName()).isEqualTo(DETAILS);
	}
}
