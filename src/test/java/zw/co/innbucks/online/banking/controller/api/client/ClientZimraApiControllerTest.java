package zw.co.innbucks.online.banking.controller.api.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.access.annotation.Secured;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.ZimraRegistrationCaptureDto;
import zw.co.innbucks.online.banking.domain.dto.ZimraRegistrationRequestDto;
import zw.co.innbucks.online.banking.domain.dto.ZimraTaxpayerDto;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.ZimraRegistrationStatus;
import zw.co.innbucks.online.banking.domain.mapper.ZimraRegistrationRequestMapper;
import zw.co.innbucks.online.banking.domain.model.ZimraRegistrationRequest;
import zw.co.innbucks.online.banking.service.ZimraRegistrationService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Thin delegation; the rules live in the service. What matters here is what reaches the service, and what does not. */
@ExtendWith(MockitoExtension.class)
class ClientZimraApiControllerTest {

	@Mock private ZimraRegistrationService       service;
	@Mock private ZimraRegistrationRequestMapper mapper;

	private MockMvc mockMvc;
	private final ObjectMapper objectMapper = new ObjectMapper();

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new ClientZimraApiController(service, mapper)).build();
		MockSecurityContext.setDefaultUser();
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	// An API answers a non-initiator with 403, where the page redirects — the class-level @Secured is the
	// URL-level half of that, and the service re-checks the permission itself.
	@Test
	void isSecuredToInitiators() {
		var secured = ClientZimraApiController.class.getAnnotation(Secured.class);
		assertThat(secured).isNotNull();
		assertThat(secured.value()).containsExactly("ROLE_CLIENT_INITIATE_TRANSACTION");
	}

	@Test
	void verifyTinDelegatesTheTinOnly() throws Exception {
		when(service.verifyTin("1001129313")).thenReturn(ZimraTaxpayerDto.builder()
				.tin("1001129313").taxpayerName("Acme").verified(true).build());

		mockMvc.perform(post("/api/client/zimra/verify-tin")
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(Map.of("tin", "1001129313"))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.verified").value(true))
				.andExpect(jsonPath("$.taxpayerName").value("Acme"));
	}

	@Test
	void initiateDelegatesTheCaptureAndIgnoresAnyParticipantInTheBody() throws Exception {
		when(service.initiate(any())).thenReturn(ActionResponseDto.builder()
				.responseCode("00").actionId("action-1").reference("REF001").twoFactorAuthEnabled(false).build());

		// A participantId smuggled into the body has nowhere to land: the DTO has no such field.
		mockMvc.perform(post("/api/client/zimra/registration")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"tin\":\"1001129313\",\"accountIds\":[\"acct-1\"],\"participantId\":\"someone-else\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.responseCode").value("00"))
				.andExpect(jsonPath("$.twoFactorAuthEnabled").value(false));

		var captor = ArgumentCaptor.forClass(ZimraRegistrationCaptureDto.class);
		verify(service).initiate(captor.capture());
		assertThat(captor.getValue().getTin()).isEqualTo("1001129313");
		assertThat(captor.getValue().getAccountIds()).containsExactly("acct-1");
	}

	@Test
	void initiateWithoutATinOrAccountsIs400BeforeTheService() throws Exception {
		mockMvc.perform(post("/api/client/zimra/registration")
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(
								ZimraRegistrationCaptureDto.builder().tin(" ").accountIds(List.of()).build())))
				.andExpect(status().isBadRequest());

		verify(service, never()).initiate(any());
	}

	@Test
	void approveForcesApprovedStatusAndAcceptsANullToken() throws Exception {
		var request = ZimraRegistrationRequest.builder().status(ZimraRegistrationStatus.COMPLETED).build();
		when(service.processApproval(any())).thenReturn(request);
		when(mapper.mapFromDomain(request)).thenReturn(ZimraRegistrationRequestDto.builder()
				.status(ZimraRegistrationStatus.COMPLETED).build());

		// The no-2FA completion: the same call, with no token at all.
		mockMvc.perform(post("/api/client/zimra/registration/approve")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"actionId\":\"1b7c3d2e-0f1a-4b2c-8d3e-5f6a7b8c9d0e\",\"reference\":\"REF001\",\"status\":\"REJECTED\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("COMPLETED"));

		var captor = ArgumentCaptor.forClass(ActionApprovalRequest.class);
		verify(service).processApproval(captor.capture());
		assertThat(captor.getValue().getStatus()).isEqualTo(ApprovalStatus.APPROVED);
		assertThat(captor.getValue().getToken()).isNull();
	}

	@Test
	void cancelDelegatesTheId() throws Exception {
		var request = ZimraRegistrationRequest.builder().status(ZimraRegistrationStatus.CANCELLED).build();
		when(service.cancel("request-1")).thenReturn(request);
		when(mapper.mapFromDomain(request)).thenReturn(ZimraRegistrationRequestDto.builder()
				.status(ZimraRegistrationStatus.CANCELLED).build());

		mockMvc.perform(post("/api/client/zimra/registration/request-1/cancel"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CANCELLED"));
	}

	@Test
	void resendGoesThroughTheServiceNotTheEngineDirectly() throws Exception {
		when(service.resendToken(any(), org.mockito.ArgumentMatchers.eq(true)))
				.thenReturn(ActionResponseDto.builder().responseCode("00").build());

		mockMvc.perform(post("/api/client/zimra/registration/resendToken/alternateChannel")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"actionId\":\"1b7c3d2e-0f1a-4b2c-8d3e-5f6a7b8c9d0e\",\"reference\":\"REF001\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.responseCode").value("00"));
	}
}
