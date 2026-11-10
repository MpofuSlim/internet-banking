package zw.co.innbucks.online.banking.controller.api.backoffice;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.TransactionDto;
import zw.co.innbucks.online.banking.domain.dto.ZimraRegistrationCaptureDto;
import zw.co.innbucks.online.banking.domain.dto.ZimraRegistrationRequestDto;
import zw.co.innbucks.online.banking.domain.dto.ZimraTaxpayerDto;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.mapper.TransactionMapper;
import zw.co.innbucks.online.banking.domain.mapper.ZimraRegistrationRequestMapper;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.domain.model.ZimraRegistrationRequest;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.FileExportService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.service.ZimraRegistrationService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The controller is thin; what it owns is keeping this tree off anything that is not a bank tax payment.
 * So the tests are about what reaches the services, and what is answered not-found before it can.
 */
@ExtendWith(MockitoExtension.class)
class BackOfficeBankTaxApiControllerTest {

	private static final String ACTION_ID = "1b7c3d2e-0f1a-4b2c-8d3e-5f6a7b8c9d0e";
	private static final String BASE      = "/api/back-office/bank-tax";

	@Mock private ZimraRegistrationService       registrationService;
	@Mock private ZimraRegistrationRequestMapper registrationMapper;
	@Mock private TransactionService             transactionService;
	@Mock private TransactionMapper              transactionMapper;
	@Mock private AuthorizationService           authorizationService;
	@Mock private ActionService                  actionService;
	@Mock private FileExportService              fileExportService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new BackOfficeBankTaxApiController(registrationService,
				registrationMapper, transactionService, transactionMapper, authorizationService, actionService,
				fileExportService)).build();
		MockSecurityContext.setUserWithPermissions(SystemPermission.ZIMRA_TAX_PAY_INITIATE,
				SystemPermission.ZIMRA_TAX_PAY_APPROVE);
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	private Transaction taxPayment(String id, String groupId) {
		var payment = Transaction.builder().type(TranType.UTILITY).extendedType(ExtendedType.PAYMENT)
				.provider("ZIMRA").providerProduct("DOMESTIC_TAX").groupId(groupId).build();
		payment.setId(id);
		when(transactionService.getClientTransaction(TestFixtures.PARTICIPANT_ID, id)).thenReturn(Optional.of(payment));
		org.mockito.Mockito.lenient().when(transactionService.isBankTaxPayment(payment)).thenReturn(true);
		return payment;
	}

	private Transaction ordinaryTransfer(String id) {
		var transfer = TestFixtures.transferTransaction();
		transfer.setId(id);
		when(transactionService.getClientTransaction(TestFixtures.PARTICIPANT_ID, id)).thenReturn(Optional.of(transfer));
		when(transactionService.isBankTaxPayment(transfer)).thenReturn(false);
		return transfer;
	}

	private static String requestId(String id) {
		return "{\"requestId\":\"" + id + "\"}";
	}

	// ----- registration: straight through to the shared service -----

	@Test
	void registrationCallsDelegateToTheSharedService() throws Exception {
		when(registrationService.verifyTin("1001129313")).thenReturn(
				ZimraTaxpayerDto.builder().tin("1001129313").verified(true).taxpayerName("InnBucks").build());
		when(registrationService.initiate(any())).thenReturn(
				ActionResponseDto.builder().responseCode("00").actionId("action-1").build());
		when(registrationService.processApproval(any())).thenReturn(new ZimraRegistrationRequest());
		when(registrationService.cancel("request-1")).thenReturn(new ZimraRegistrationRequest());
		when(registrationMapper.mapFromDomain(any())).thenReturn(new ZimraRegistrationRequestDto());
		when(registrationService.resendToken(any(), anyBoolean()))
				.thenReturn(ActionResponseDto.builder().responseCode("00").build());

		mockMvc.perform(post(BASE + "/registration/verify-tin").contentType(MediaType.APPLICATION_JSON)
						.content("{\"tin\":\"1001129313\"}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.verified").value(true));

		mockMvc.perform(post(BASE + "/registration").contentType(MediaType.APPLICATION_JSON)
						.content("{\"tin\":\"1001129313\",\"accounts\":[{\"accountNumber\":\"333103\",\"branchCode\":\"004\","
								+ "\"holderName\":\"What The Browser Claims\"}]}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.responseCode").value("00"));
		var capture = ArgumentCaptor.forClass(ZimraRegistrationCaptureDto.class);
		verify(registrationService).initiate(capture.capture());
		assertThat(capture.getValue().getAccounts()).hasSize(1);
		assertThat(capture.getValue().getAccounts().get(0).getAccountNumber()).isEqualTo("333103");
		assertThat(capture.getValue().getAccounts().get(0).getBranchCode()).isEqualTo("004");
		assertThat(capture.getValue().getAccountIds()).isNull();

		mockMvc.perform(post(BASE + "/registration/approve").contentType(MediaType.APPLICATION_JSON)
						.content("{\"actionId\":\"" + ACTION_ID + "\",\"reference\":\"REF001\",\"status\":\"REJECTED\"}"))
				.andExpect(status().isOk());
		var approval = ArgumentCaptor.forClass(ActionApprovalRequest.class);
		verify(registrationService).processApproval(approval.capture());
		assertThat(approval.getValue().getStatus()).as("the endpoint decides the verb, not the body")
				.isEqualTo(ApprovalStatus.APPROVED);

		mockMvc.perform(post(BASE + "/registration/request-1/cancel")).andExpect(status().isOk());
		verify(registrationService).cancel("request-1");

		var token = "{\"actionId\":\"" + ACTION_ID + "\",\"reference\":\"REF001\"}";
		mockMvc.perform(post(BASE + "/registration/resendToken").contentType(MediaType.APPLICATION_JSON).content(token))
				.andExpect(status().isOk());
		mockMvc.perform(post(BASE + "/registration/resendToken/alternateChannel")
						.contentType(MediaType.APPLICATION_JSON).content(token))
				.andExpect(status().isOk());
		verify(registrationService).resendToken(any(), eq(false));
		verify(registrationService).resendToken(any(), eq(true));
		// The engine's own resend has no initiator gate; it must never be reached directly from here.
		verify(authorizationService, never()).resendActionToken(any(), anyBoolean());
	}

	// ----- payments -----

	@Test
	void aCaptureIsStampedAsDomesticTaxWhateverTheBodySaid() throws Exception {
		when(transactionMapper.mapToDomain(any(TransactionDto.class))).thenAnswer(i -> {
			TransactionDto dto = i.getArgument(0);
			var mapped = Transaction.builder().type(TranType.TRANSFER).extendedType(ExtendedType.RTGS)
					.provider("Econet").providerProduct("CUSTOMS_DUTY").build();
			mapped.setId(dto.getId());
			return mapped;
		});
		when(transactionService.initiate(any())).thenReturn(ActionResponseDto.builder().responseCode("003").build());

		mockMvc.perform(post(BASE + "/payments/initiate").contentType(MediaType.APPLICATION_JSON)
						.content("{\"id\":\"some-existing-row\",\"type\":\"TRANSFER\",\"extendedType\":\"RTGS\","
								+ "\"amount\":100,\"currency\":\"USD\",\"beneficiaryAccount\":\"4000000004\"}"))
				.andExpect(status().isOk());

		var captured = ArgumentCaptor.forClass(Transaction.class);
		verify(transactionService).initiate(captured.capture());
		assertThat(captured.getValue().getType()).isEqualTo(TranType.UTILITY);
		assertThat(captured.getValue().getExtendedType()).isEqualTo(ExtendedType.PAYMENT);
		assertThat(captured.getValue().getProvider()).isEqualTo("ZIMRA");
		assertThat(captured.getValue().getProviderProduct()).isEqualTo("DOMESTIC_TAX");
		assertThat(captured.getValue().getId()).as("never a re-initiation of an existing row").isNull();
	}

	@Test
	void anOrdinaryTransferIsNotFoundOnEveryByIdEndpoint() throws Exception {
		ordinaryTransfer("tx-transfer");

		mockMvc.perform(post(BASE + "/payments/cancel").contentType(MediaType.APPLICATION_JSON)
				.content(requestId("tx-transfer"))).andExpect(status().isNotFound());
		mockMvc.perform(post(BASE + "/payments/initiate/approval").contentType(MediaType.APPLICATION_JSON)
				.content(requestId("tx-transfer"))).andExpect(status().isNotFound());
		mockMvc.perform(post(BASE + "/payments/reject").contentType(MediaType.APPLICATION_JSON)
				.content(requestId("tx-transfer"))).andExpect(status().isNotFound());
		mockMvc.perform(get(BASE + "/payments/tx-transfer/report")).andExpect(status().isNotFound());

		verify(transactionService, never()).cancelTransaction(anyString());
		verify(transactionService, never()).initiateApproval(anyString());
		verify(transactionService, never()).processApproval(any());
		verify(fileExportService, never()).generateTransactionConfirmation(any(Transaction.class));
	}

	@Test
	void anotherDepartmentsPaymentAndAnUnknownIdAreNotFoundToo() throws Exception {
		taxPayment("tx-other-dept", "dept-treasury");
		MockSecurityContext.setUserWithPermissions(SystemPermission.ZIMRA_TAX_PAY_INITIATE).setGroupId("dept-finance");
		when(transactionService.getClientTransaction(TestFixtures.PARTICIPANT_ID, "tx-missing")).thenReturn(Optional.empty());

		mockMvc.perform(post(BASE + "/payments/cancel").contentType(MediaType.APPLICATION_JSON)
				.content(requestId("tx-other-dept"))).andExpect(status().isNotFound());
		mockMvc.perform(get(BASE + "/payments/tx-other-dept/report")).andExpect(status().isNotFound());
		mockMvc.perform(post(BASE + "/payments/cancel").contentType(MediaType.APPLICATION_JSON)
				.content(requestId("tx-missing"))).andExpect(status().isNotFound());

		verify(transactionService, never()).cancelTransaction(anyString());
	}

	@Test
	void aBankTaxPaymentReachesTheSharedTransactionService() throws Exception {
		var payment = taxPayment("tx-tax", null);
		when(transactionService.cancelTransaction("tx-tax")).thenReturn(payment);
		when(transactionService.initiateApproval("tx-tax"))
				.thenReturn(ActionResponseDto.builder().responseCode("00").build());
		when(transactionService.processApproval(any())).thenReturn(payment);
		when(transactionMapper.mapFromDomain(any())).thenReturn(new TransactionDto());
		when(fileExportService.generateTransactionConfirmation(payment))
				.thenReturn(new ByteArrayInputStream(new byte[]{1}));

		mockMvc.perform(post(BASE + "/payments/cancel").contentType(MediaType.APPLICATION_JSON)
				.content(requestId("tx-tax"))).andExpect(status().isOk());
		mockMvc.perform(post(BASE + "/payments/initiate/approval").contentType(MediaType.APPLICATION_JSON)
				.content(requestId("tx-tax"))).andExpect(status().isOk());
		mockMvc.perform(post(BASE + "/payments/reject").contentType(MediaType.APPLICATION_JSON)
				.content("{\"requestId\":\"tx-tax\",\"message\":\"wrong amount\"}")).andExpect(status().isOk());
		mockMvc.perform(post(BASE + "/payments/approve").contentType(MediaType.APPLICATION_JSON)
						.content("{\"actionId\":\"" + ACTION_ID + "\",\"reference\":\"REF001\",\"token\":\"123456\"}"))
				.andExpect(status().isOk());
		mockMvc.perform(get(BASE + "/payments/tx-tax/report")).andExpect(status().isOk());

		verify(transactionService).cancelTransaction("tx-tax");
		var decisions = ArgumentCaptor.forClass(ActionApprovalRequest.class);
		verify(transactionService, org.mockito.Mockito.times(2)).processApproval(decisions.capture());
		assertThat(decisions.getAllValues()).extracting(ActionApprovalRequest::getStatus)
				.containsExactly(ApprovalStatus.REJECTED, ApprovalStatus.APPROVED);
		assertThat(decisions.getAllValues().get(0).getResourceId()).isEqualTo("tx-tax");
		assertThat(decisions.getAllValues().get(0).getMessage()).isEqualTo("wrong amount");
	}

	@Test
	void aCodeIsOnlyReSentForABankTaxPaymentAction() throws Exception {
		var token = "{\"actionId\":\"" + ACTION_ID + "\",\"reference\":\"REF001\"}";
		when(actionService.getAndValidateAction(ACTION_ID, TestFixtures.PARTICIPANT_ID))
				.thenReturn(TestFixtures.queuedAction(Action.TRANSACTION, AuthType.BASIC, "teller"));

		mockMvc.perform(post(BASE + "/payments/resend-token").contentType(MediaType.APPLICATION_JSON).content(token))
				.andExpect(status().isNotFound());
		mockMvc.perform(post(BASE + "/payments/resendToken/alternateChannel")
						.contentType(MediaType.APPLICATION_JSON).content(token))
				.andExpect(status().isNotFound());
		verify(authorizationService, never()).resendActionToken(any(), anyBoolean());

		when(actionService.getAndValidateAction(ACTION_ID, TestFixtures.PARTICIPANT_ID))
				.thenReturn(TestFixtures.queuedAction(Action.BANK_TAX_PAYMENT, AuthType.BASIC, "maker"));
		when(authorizationService.resendActionToken(any(), anyBoolean()))
				.thenReturn(ActionResponseDto.builder().responseCode("00").build());

		mockMvc.perform(post(BASE + "/payments/resend-token").contentType(MediaType.APPLICATION_JSON).content(token))
				.andExpect(status().isOk());
		mockMvc.perform(post(BASE + "/payments/resendToken/alternateChannel")
						.contentType(MediaType.APPLICATION_JSON).content(token))
				.andExpect(status().isOk());
		verify(authorizationService).resendActionToken(any(), eq(false));
		verify(authorizationService).resendActionToken(any(), eq(true));
	}

	@Test
	void theListIsTheBankTaxListScopedToTheViewersDepartment() throws Exception {
		MockSecurityContext.setUserWithPermissions(SystemPermission.ZIMRA_TAX_PAY_APPROVE).setGroupId("dept-finance");
		when(transactionService.getBankTaxPayments(eq(TestFixtures.PARTICIPANT_ID), eq("dept-finance"), eq("ZM"), any()))
				.thenReturn(new PageImpl<>(List.of()));
		when(transactionMapper.mapFromDomainList(any())).thenReturn(List.of());

		mockMvc.perform(get(BASE + "/payments/paginated").param("draw", "1").param("start", "0")
						.param("length", "10").param("search", "ZM"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.recordsTotal").value(0));

		verify(transactionService, never()).getBackOfficeTransfers(any(), any(), any(), any());
	}

	@Test
	void openPaymentsLeaveOutAnotherDepartments() throws Exception {
		MockSecurityContext.setUserWithPermissions(SystemPermission.ZIMRA_TAX_PAY_INITIATE).setGroupId("dept-finance");
		var mine = Transaction.builder().groupId("dept-finance").build();
		var theirs = Transaction.builder().groupId("dept-treasury").build();
		when(transactionService.getOpenBankTaxPayments(TestFixtures.PARTICIPANT_ID)).thenReturn(List.of(mine, theirs));
		when(transactionMapper.mapFromDomainList(any())).thenReturn(List.of());

		mockMvc.perform(get(BASE + "/payments/open")).andExpect(status().isOk());

		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<Transaction>> shown = ArgumentCaptor.forClass(List.class);
		verify(transactionMapper).mapFromDomainList(shown.capture());
		assertThat(shown.getValue()).containsExactly(mine);
	}

	@Test
	void theApproveEndpointIsLeftToTheEngine() throws Exception {
		// It carries an action id, not a transaction: the engine refuses anything this caller's
		// permission does not cover, so nothing is looked up here first.
		when(transactionService.processApproval(any())).thenReturn(new Transaction());
		when(transactionMapper.mapFromDomain(any())).thenReturn(new TransactionDto());

		mockMvc.perform(post(BASE + "/payments/approve").contentType(MediaType.APPLICATION_JSON)
						.content("{\"actionId\":\"" + ACTION_ID + "\",\"reference\":\"REF001\",\"token\":\"123456\"}"))
				.andExpect(status().isOk());

		verify(transactionService, never()).getClientTransaction(anyString(), anyString());
		verify(transactionService).processApproval(any());
		verify(transactionService, never()).initiate(isNull());
	}
}
