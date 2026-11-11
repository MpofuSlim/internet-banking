package zw.co.innbucks.online.banking.controller.api.backoffice;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.mapper.TransactionMapper;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.FileExportService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The back-office Transactions history is one list for ordinary transfers and the bank's own tax
 * payments. What the controller owns is WHICH kind each viewer is given, read off the session: these
 * tests pin that a teller is never handed a tax payment and finance never a transfer.
 */
@ExtendWith(MockitoExtension.class)
class BackOfficeTransactionApiControllerTest {

	private static final String PAGINATED = "/api/back-office/transactions/paginated";

	@Mock private TransactionMapper    mapper;
	@Mock private TransactionService   transactionService;
	@Mock private AuthorizationService authorizationService;
	@Mock private FileExportService    fileExportService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new BackOfficeTransactionApiController(mapper,
				transactionService, authorizationService, fileExportService)).build();
		when(transactionService.getBackOfficeTransactions(any(), any(), any(), anyBoolean(), anyBoolean(), any()))
				.thenReturn(new PageImpl<>(List.of()));
		when(mapper.mapFromDomainList(any())).thenReturn(List.of());
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	private void read() throws Exception {
		mockMvc.perform(get(PAGINATED).param("draw", "1").param("start", "0").param("length", "10"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.recordsTotal").value(0));
	}

	private void verifyRead(boolean includeTransfers, boolean includeBankTax) {
		verify(transactionService).getBackOfficeTransactions(eq(TestFixtures.PARTICIPANT_ID), isNull(), isNull(),
				eq(includeTransfers), eq(includeBankTax), any());
	}

	@Test
	void aTellerIsGivenTransfersAndNeverABankTaxPayment() throws Exception {
		MockSecurityContext.setUserWithPermissions(SystemPermission.TRANSFER_VIEW);
		read();
		verifyRead(true, false);
	}

	@Test
	void theTaxMakerIsGivenBankTaxPaymentsAndNeverATransfer() throws Exception {
		MockSecurityContext.setUserWithPermissions(SystemPermission.ZIMRA_TAX_PAY_INITIATE);
		read();
		verifyRead(false, true);
	}

	@Test
	void theTaxCheckerIsGivenBankTaxPaymentsAndNeverATransfer() throws Exception {
		MockSecurityContext.setUserWithPermissions(SystemPermission.ZIMRA_TAX_PAY_APPROVE);
		read();
		verifyRead(false, true);
	}

	@Test
	void aHolderOfBothIsGivenBoth() throws Exception {
		MockSecurityContext.setUserWithPermissions(SystemPermission.TRANSFER_VIEW,
				SystemPermission.ZIMRA_TAX_PAY_APPROVE);
		read();
		verifyRead(true, true);
	}

	@Test
	void anAdministratorIsGivenBoth() throws Exception {
		MockSecurityContext.setUserWithPermissions(SystemPermission.ROLE_ADMIN);
		read();
		verifyRead(true, true);
	}

	@Test
	void theRequestCannotAskForAKindTheViewerMayNotSee() throws Exception {
		MockSecurityContext.setUserWithPermissions(SystemPermission.TRANSFER_VIEW);

		mockMvc.perform(get(PAGINATED).param("draw", "1").param("start", "0").param("length", "10")
						.param("includeBankTax", "true"))
				.andExpect(status().isOk());

		verifyRead(true, false);
	}

	@Test
	void theHistoryStaysScopedToTheViewersDepartment() throws Exception {
		MockSecurityContext.setUserWithPermissions(SystemPermission.ZIMRA_TAX_PAY_APPROVE).setGroupId("dept-finance");

		mockMvc.perform(get(PAGINATED).param("draw", "1").param("start", "0").param("length", "10")
						.param("search", "ZM"))
				.andExpect(status().isOk());

		verify(transactionService).getBackOfficeTransactions(eq(TestFixtures.PARTICIPANT_ID), eq("dept-finance"),
				eq("ZM"), eq(false), eq(true), any());
	}
}
