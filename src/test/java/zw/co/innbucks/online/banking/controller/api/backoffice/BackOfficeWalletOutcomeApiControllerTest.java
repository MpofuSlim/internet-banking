package zw.co.innbucks.online.banking.controller.api.backoffice;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.domain.dto.HeldWalletTransferDto;
import zw.co.innbucks.online.banking.domain.dto.WalletOutcomeSettleRequest;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.util.HeldWalletState;
import zw.co.innbucks.online.banking.util.WalletLegVerdict;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class BackOfficeWalletOutcomeApiControllerTest {

	private static final String BASE = "/api/back-office/transactions/wallet-outcomes";

	@Mock private TransactionService transactionService;

	private MockMvc mockMvc;
	private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new BackOfficeWalletOutcomeApiController(transactionService)).build();
	}

	@Test
	void theTableCarriesEachRowsStateAndClient() throws Exception {
		var row = HeldWalletTransferDto.builder().id("tx-1").clientName("Acme Holdings")
				.state(HeldWalletState.BANK_CREDIT_UNCONFIRMED)
				.stateLabel(HeldWalletState.BANK_CREDIT_UNCONFIRMED.getLabel()).build();
		when(transactionService.getHeldWalletTransfers(any())).thenReturn(new PageImpl<>(List.of(row)));

		mockMvc.perform(get(BASE).param("draw", "3").param("start", "0").param("length", "10"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.draw").value(3))
				.andExpect(jsonPath("$.recordsTotal").value(1))
				.andExpect(jsonPath("$.data[0].state").value("BANK_CREDIT_UNCONFIRMED"))
				.andExpect(jsonPath("$.data[0].stateLabel").value("Bank credit not confirmed"))
				.andExpect(jsonPath("$.data[0].clientName").value("Acme Holdings"));
	}

	@Test
	void theCountIsTheServicesCount() throws Exception {
		when(transactionService.countHeldWalletTransfers()).thenReturn(4L);

		mockMvc.perform(get(BASE + "/count"))
				.andExpect(status().isOk())
				.andExpect(content().string("4"));
	}

	@Test
	void aSettlePassesTheVerdictReasonAttestationAndCheckedStateThrough() throws Exception {
		when(transactionService.settleHeldWalletLegByHand("tx-1", WalletLegVerdict.DECLINED, "Not on the platform", true,
				HeldWalletState.WALLET_DEBIT_UNCONFIRMED))
				.thenReturn(HeldWalletTransferDto.builder().id("tx-1").responseCode("006").build());

		mockMvc.perform(post(BASE + "/tx-1/settle")
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(new WalletOutcomeSettleRequest(WalletLegVerdict.DECLINED,
								"Not on the platform", true, HeldWalletState.WALLET_DEBIT_UNCONFIRMED))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.responseCode").value("006"));
	}

	// Without the state the officer checked, the service cannot tell a payment that moved on since.
	@Test
	void aSettleWithoutTheCheckedStateIsABadRequest() throws Exception {
		mockMvc.perform(post(BASE + "/tx-1/settle")
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(
								new WalletOutcomeSettleRequest(WalletLegVerdict.PAID, "checked", true, null))))
				.andExpect(status().isBadRequest());

		verify(transactionService, never()).settleHeldWalletLegByHand(anyString(), any(), any(), anyBoolean(), any());
	}

	// The attestation is the service's to enforce (it audits the refusal); the controller only checks shape.
	@Test
	void aSettleWithoutAVerdictOrReasonIsABadRequestAndNeverReachesTheService() throws Exception {
		mockMvc.perform(post(BASE + "/tx-1/settle")
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(new WalletOutcomeSettleRequest(null, "reason", true,
								HeldWalletState.WALLET_DEBIT_UNCONFIRMED))))
				.andExpect(status().isBadRequest());
		mockMvc.perform(post(BASE + "/tx-1/settle")
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(
								new WalletOutcomeSettleRequest(WalletLegVerdict.PAID, " ", true,
								HeldWalletState.WALLET_DEBIT_UNCONFIRMED))))
				.andExpect(status().isBadRequest());
		mockMvc.perform(post(BASE + "/tx-1/settle")
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(
								new WalletOutcomeSettleRequest(WalletLegVerdict.PAID, "x".repeat(501), true,
								HeldWalletState.WALLET_DEBIT_UNCONFIRMED))))
				.andExpect(status().isBadRequest());

		verify(transactionService, never()).settleHeldWalletLegByHand(anyString(), any(), any(), anyBoolean(), any());
	}
}
