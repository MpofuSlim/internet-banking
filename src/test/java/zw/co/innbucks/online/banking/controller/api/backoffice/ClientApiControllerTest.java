package zw.co.innbucks.online.banking.controller.api.backoffice;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.StatusUpdateDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateClientDetailsDto;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.mapper.ParticipantMapper;
import zw.co.innbucks.online.banking.service.BackOfficeChangeRequestService;
import zw.co.innbucks.online.banking.service.ClientConversionService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.util.ResponseCodes;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The two generic client mutations that are deliberately closed off.
 *
 * <p>{@code ClientApiController} inherits a create/update/delete trio from the shared base API. Those
 * inherited methods operate on the RAW entity: no scoping to the client being edited, no validation
 * of what is being written, and no change request left behind. A generic PUT could therefore rewrite
 * a company's authorisation type — the setting that decides how many people must sign off before its
 * money moves — and a generic DELETE could soft-delete a whole company, both without passing any of
 * the checks the purpose-built endpoints apply and without a second officer ever seeing it.
 *
 * <p>They are closed with a 405 rather than simply left unmapped, so a caller (or a stale front-end
 * build) gets a clear refusal instead of a 404 that reads like a typo. This test is what stops them
 * quietly reopening: an override deleted during a refactor restores the inherited, unguarded
 * behaviour, and nothing else in the application would notice.
 */
@ExtendWith(MockitoExtension.class)
class ClientApiControllerTest {

	private static final String CLIENT_ID = "client-1";

	@Mock private ParticipantService             service;
	@Mock private ParticipantMapper              mapper;
	@Mock private ClientConversionService        conversionService;
	@Mock private BackOfficeChangeRequestService changeRequestService;

	private MockMvc mockMvc;

	private final ObjectMapper objectMapper = new ObjectMapper();

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(
				new ClientApiController(service, mapper, conversionService, changeRequestService)).build();
	}

	@Nested
	@DisplayName("the inherited generic mutations are closed")
	class GenericMutationsClosed {

		@Test
		void theGenericPutIsRefused() throws Exception {

			mockMvc.perform(put("/api/back-office/client/" + CLIENT_ID)
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"name\":\"Acme Corp\",\"authType\":\"SIMPLE\"}"))
					.andExpect(status().isMethodNotAllowed());

			// Nothing reached the persistence layer: the refusal has to happen before the write, not
			// as a message returned after one.
			verifyNoInteractions(service, mapper, changeRequestService);
		}

		@Test
		void theGenericDeleteIsRefused() throws Exception {

			mockMvc.perform(delete("/api/back-office/client/" + CLIENT_ID))
					.andExpect(status().isMethodNotAllowed());

			verifyNoInteractions(service, mapper, changeRequestService);
		}
	}

	/**
	 * The three purpose-built mutations, each of which now CAPTURES a change rather than applying one.
	 * This controller carries no method-level authorization, so the SecurityConfig URL rules are the
	 * whole gate on WHO may call them; what these tests pin is what the call then asks for — the right
	 * operation, against the right client, with the payload the approved handler reads back.
	 */
	@Nested
	@DisplayName("the client mutations capture a change instead of applying one")
	class Captures {

		private void stubCapture() throws ValidationException {

			when(changeRequestService.submit(any(), any(), any(), any(), any()))
					.thenReturn(ActionResponseDto.builder()
							.actionId("request-1")
							.responseCode(ResponseCodes.TRAN_PENDING_AUTHORIZATION)
							.build());
		}

		private UpdateClientDetailsDto details() {

			UpdateClientDetailsDto request = new UpdateClientDetailsDto();
			request.setName("Acme Corp");
			request.setEmail("ops@acme.example");
			request.setAuthType(AuthType.EXTENDED);
			request.setTwoFactorAuthEnabled(true);
			request.setRtgsStpEnabled(false);
			return request;
		}

		/**
		 * Changing a client's authorisation type decides how many people must sign off before that
		 * company's money moves. Applying it on one officer's say-so would let the same person lower
		 * the bar and then walk through it.
		 */
		@Test
		void detailsAreCapturedAgainstTheClientInThePath() throws Exception {

			stubCapture();

			mockMvc.perform(put("/api/back-office/client/" + CLIENT_ID + "/details")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(details())))
					.andExpect(status().isOk());

			// A participant is its own target, and the queue label is the name the change would give it.
			verify(changeRequestService).submit(eq(BackOfficeOperation.UPDATE_CLIENT_DETAILS),
					eq(CLIENT_ID), eq(CLIENT_ID), eq("Acme Corp"), any(UpdateClientDetailsDto.class));
			verify(service, never()).updateClientDetails(anyString(), any());
		}

		@Test
		void anInvalidDetailChangeIsRefusedBeforeItIsCaptured() throws Exception {

			UpdateClientDetailsDto request = details();
			request.setEmail("not-an-email");

			mockMvc.perform(put("/api/back-office/client/" + CLIENT_ID + "/details")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(request)))
					.andExpect(status().isBadRequest());

			verifyNoInteractions(changeRequestService);
		}

		/**
		 * This endpoint takes the client id from the BODY — there is no path segment to key on — so
		 * the id in the request becomes both the client and the target. It is also why the URL rule
		 * gating it cannot be narrowed per client, and why the capture matters that much more.
		 */
		@Test
		void statusIsCapturedAgainstTheClientNamedInTheBody() throws Exception {

			stubCapture();

			mockMvc.perform(put("/api/back-office/client/status")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"id\":\"" + CLIENT_ID + "\",\"status\":\"INACTIVE\"}"))
					.andExpect(status().isOk());

			verify(changeRequestService).submit(eq(BackOfficeOperation.CHANGE_CLIENT_STATUS),
					eq(CLIENT_ID), eq(CLIENT_ID), eq("INACTIVE"), any(StatusUpdateDto.class));
			verify(service, never()).changeActiveStatus(anyString(), anyBoolean());
		}

		/**
		 * PUT /status must route to the status capture, not to the inherited generic PUT /{id} that
		 * this controller closes with a 405. A literal segment outranks a path variable in Spring's
		 * matching, and if that ever stopped being true, deactivating a client would start answering
		 * "operation not supported" with no other sign that anything had changed.
		 */
		@Test
		void theLiteralStatusPathWinsOverTheDisabledGenericPut() throws Exception {

			stubCapture();

			mockMvc.perform(put("/api/back-office/client/status")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"id\":\"" + CLIENT_ID + "\",\"status\":\"ACTIVE\"}"))
					.andExpect(status().isOk());

			verify(changeRequestService).submit(eq(BackOfficeOperation.CHANGE_CLIENT_STATUS),
					anyString(), anyString(), eq("ACTIVE"), any());
		}

		/**
		 * A conversion rewrites what kind of client this is, which changes the screens, the features
		 * and the nav the company's own users get. It carries no payload — the client id is the whole
		 * of the request — so the handler's snapshot is what proves the target has not moved.
		 */
		@Test
		void conversionIsCapturedWithNoPayload() throws Exception {

			stubCapture();

			mockMvc.perform(post("/api/back-office/client/" + CLIENT_ID + "/convert-to-individual"))
					.andExpect(status().isOk());

			verify(changeRequestService).submit(eq(BackOfficeOperation.CONVERT_TO_INDIVIDUAL),
					eq(CLIENT_ID), eq(CLIENT_ID), isNull(), isNull());
			verifyNoInteractions(conversionService);
		}
	}

	/**
	 * "003" means captured and waiting for a checker; "00" means the kill switch is off and the change
	 * applied inline. The browser branches on exactly this code to decide whether to say "sent for
	 * approval" or "saved", so the controller must pass the service's verdict through untouched — and
	 * both shapes travel the same code path, because the switch is read inside the service and never
	 * by the endpoint.
	 */
	@Nested
	@DisplayName("the service's verdict reaches the browser unchanged")
	class ResponsePassThrough {

		@Test
		void pendingCapturesAnswer003() throws Exception {

			when(changeRequestService.submit(any(), any(), any(), any(), any()))
					.thenReturn(ActionResponseDto.builder()
							.responseCode(ResponseCodes.TRAN_PENDING_AUTHORIZATION)
							.actionId("request-1")
							.build());

			mockMvc.perform(post("/api/back-office/client/" + CLIENT_ID + "/convert-to-individual"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.responseCode").value(ResponseCodes.TRAN_PENDING_AUTHORIZATION))
					.andExpect(jsonPath("$.actionId").value("request-1"));
		}

		@Test
		void inlineApplicationAnswers00() throws Exception {

			when(changeRequestService.submit(any(), any(), any(), any(), any()))
					.thenReturn(ActionResponseDto.builder()
							.responseCode(ResponseCodes.SUCCESS)
							.resourceId(CLIENT_ID)
							.build());

			mockMvc.perform(post("/api/back-office/client/" + CLIENT_ID + "/convert-to-individual"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.responseCode").value(ResponseCodes.SUCCESS))
					.andExpect(jsonPath("$.resourceId").value(CLIENT_ID));

			// Applied inline or not, the conversion service is never called from here — it is reached
			// through the operation's handler, so there is no second code path to drift out of step.
			verifyNoInteractions(conversionService);
		}
	}
}
