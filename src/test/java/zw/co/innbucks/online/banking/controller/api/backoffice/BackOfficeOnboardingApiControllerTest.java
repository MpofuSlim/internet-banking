package zw.co.innbucks.online.banking.controller.api.backoffice;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.BackOfficeChangeRequestDto;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeChangeRequestStatus;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.BackOfficeChangeRequestService;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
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
 * The capture-and-decide surface of the back office dual-control gate.
 *
 * <p>The controller is thin on purpose, which is exactly why it is worth pinning: the operation it
 * names is the discriminator that later selects the handler, and the client id it passes is taken
 * from the URL the caller was authorised on rather than from the body. Hand {@code submit} the wrong
 * operation and an approved change applies something the checker never saw; hand it the wrong client
 * and a new user lands in a different company.
 */
@ExtendWith(MockitoExtension.class)
class BackOfficeOnboardingApiControllerTest {

	private static final String BASE       = "/api/back-office/onboarding";
	private static final String REQUEST_ID = "request-1";
	// The approval machinery validates these two shapes before the controller is ever reached, so a
	// throwaway value here would fail as a bad request and prove nothing about the delegation.
	private static final String ACTION_ID  = "11111111-1111-1111-1111-111111111111";
	private static final String REFERENCE  = "REF1234";

	@Mock private BackOfficeChangeRequestService service;
	@Mock private AuthorizationService          authorizationService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders
				.standaloneSetup(new BackOfficeOnboardingApiController(service, authorizationService))
				.build();
	}

	private void stubCapture() throws ValidationException {
		when(service.submit(any(), any(), any(), any(), any()))
				.thenReturn(ActionResponseDto.builder().responseCode("00").build());
	}

	private void stubDecision() {
		when(service.processApproval(any())).thenReturn(new BackOfficeChangeRequest());
		when(service.toDto(any())).thenReturn(BackOfficeChangeRequestDto.builder().id(REQUEST_ID).build());
	}

	@Nested
	@DisplayName("capture — each endpoint names its own operation")
	class Capture {

		@Test
		void aCorporateUserIsCapturedAgainstTheClientInTheUrl() throws Exception {

			stubCapture();

			mockMvc.perform(post(BASE + "/client/client-1/user")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"firstName\":\"John\",\"lastName\":\"Smith\","
									+ "\"email\":\"john.smith@example.com\","
									+ "\"credential\":{\"username\":\"jsmith\"}}"))
					.andExpect(status().isOk());

			// Target id is null: the user does not exist yet, so there is nothing for the
			// one-in-flight guard to key on.
			verify(service).submit(eq(BackOfficeOperation.CREATE_CORPORATE_USER), eq("client-1"),
					isNull(), eq("jsmith"), any());
		}

		@Test
		void anAccountLinkIsCapturedWithTheAccountNumberAsItsQueueLabel() throws Exception {

			stubCapture();

			mockMvc.perform(post(BASE + "/client/client-1/account")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"accountNumber\":\"0100140914401\",\"name\":\"Main Account\"}"))
					.andExpect(status().isOk());

			verify(service).submit(eq(BackOfficeOperation.LINK_CLIENT_ACCOUNT), eq("client-1"),
					isNull(), eq("0100140914401"), any());
		}

		@Test
		void anApprovalTierSaveIsKeyedOnTheClientItReplaces() throws Exception {

			stubCapture();

			mockMvc.perform(post(BASE + "/client/client-1/approval-tiers")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"tiers\":[{\"name\":\"Tier 1\",\"tierLevel\":1,"
									+ "\"requiredApprovals\":1,\"memberIds\":[\"user-1\"],"
									+ "\"limits\":[{\"currency\":\"ZWG\",\"maxAmount\":1000}]}]}"))
					.andExpect(status().isOk());

			// The client is BOTH the client and the target here: a tier save replaces the whole
			// ruleset, so two pending saves for one client are two people writing over each other.
			verify(service).submit(eq(BackOfficeOperation.CONFIGURE_APPROVAL_TIERS), eq("client-1"),
					eq("client-1"), eq("1 approval tier"), any());
		}

		@Test
		void anIndividualIsCapturedWithNoClientBecauseTheHandlerCreatesOne() throws Exception {

			stubCapture();

			mockMvc.perform(post(BASE + "/individual")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"firstName\":\"John\",\"lastName\":\"Smith\","
									+ "\"email\":\"john.smith@example.com\",\"msisdn\":\"263771234567\","
									+ "\"username\":\"jsmith01\","
									+ "\"transactionConfirmationEnabled\":true}"))
					.andExpect(status().isOk());

			verify(service).submit(eq(BackOfficeOperation.CREATE_INDIVIDUAL_CLIENT), isNull(), isNull(),
					eq("John Smith"), any());
		}
	}

	@Nested
	@DisplayName("reject — the reason is mandatory on the server")
	class Reject {

		@Test
		void aBlankReasonIsRefused() throws Exception {

			// Enforced here and not only in the browser: a maker told nothing more than "rejected"
			// has no way to know what to fix, so they capture the same request again unchanged and
			// the pair of them loop. An edited or scripted request must hit the same wall the form
			// does.
			mockMvc.perform(post(BASE + "/requests/reject")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"requestId\":\"" + REQUEST_ID + "\",\"message\":\"   \"}"))
					.andExpect(status().isBadRequest());

			verify(service, never()).processApproval(any());
		}

		@Test
		void anAbsentReasonIsRefused() throws Exception {

			mockMvc.perform(post(BASE + "/requests/reject")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"requestId\":\"" + REQUEST_ID + "\"}"))
					.andExpect(status().isBadRequest());

			verify(service, never()).processApproval(any());
		}

		@Test
		void aReasonedRejectionCarriesBothTheDecisionAndTheReason() throws Exception {

			stubDecision();

			mockMvc.perform(post(BASE + "/requests/reject")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"requestId\":\"" + REQUEST_ID + "\","
									+ "\"message\":\"The account belongs to a different company\"}"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.id").value(REQUEST_ID));

			ArgumentCaptor<ActionApprovalRequest> captor =
					ArgumentCaptor.forClass(ActionApprovalRequest.class);
			verify(service).processApproval(captor.capture());

			assertThat(captor.getValue().getStatus()).isEqualTo(ApprovalStatus.REJECTED);
			assertThat(captor.getValue().getResourceId()).isEqualTo(REQUEST_ID);
			assertThat(captor.getValue().getMessage())
					.isEqualTo("The account belongs to a different company");
		}
	}

	@Nested
	@DisplayName("approve, cancel and the code that precedes them")
	class Decide {

		@Test
		void approveForcesTheApprovedDecisionRatherThanTrustingTheBody() throws Exception {

			stubDecision();

			// The status is set server-side. Taking it from the body would let one endpoint reject
			// as easily as approve, and both would be recorded as whatever the caller typed.
			mockMvc.perform(post(BASE + "/requests/approve")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"actionId\":\"" + ACTION_ID + "\",\"reference\":\"" + REFERENCE
									+ "\",\"resourceId\":\"" + REQUEST_ID + "\",\"status\":\"REJECTED\"}"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.id").value(REQUEST_ID));

			ArgumentCaptor<ActionApprovalRequest> captor =
					ArgumentCaptor.forClass(ActionApprovalRequest.class);
			verify(service).processApproval(captor.capture());

			assertThat(captor.getValue().getStatus()).isEqualTo(ApprovalStatus.APPROVED);
		}

		@Test
		void initiatingTheApprovalIssuesTheCodeForThatRequest() throws Exception {

			when(service.initiateApproval(REQUEST_ID))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());

			mockMvc.perform(post(BASE + "/requests/initiate/approval")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"requestId\":\"" + REQUEST_ID + "\"}"))
					.andExpect(status().isOk());

			verify(service).initiateApproval(REQUEST_ID);
		}

		@Test
		void cancelWithdrawsTheNamedRequest() throws Exception {

			when(service.cancel(REQUEST_ID)).thenReturn(new BackOfficeChangeRequest());
			when(service.toDto(any())).thenReturn(BackOfficeChangeRequestDto.builder().id(REQUEST_ID).build());

			mockMvc.perform(post(BASE + "/requests/" + REQUEST_ID + "/cancel"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.id").value(REQUEST_ID));

			verify(service).cancel(REQUEST_ID);
		}
	}

	@Nested
	@DisplayName("the queue the checker works from")
	class Queue {

		@Test
		void returnsThePagedRowsAgainstTheRequestedStatus() throws Exception {

			var row = new BackOfficeChangeRequest();
			when(service.getQueue(eq(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION), any()))
					.thenReturn(new PageImpl<>(List.of(row)));
			when(service.toDto(row)).thenReturn(BackOfficeChangeRequestDto.builder()
					.id(REQUEST_ID)
					.operation(BackOfficeOperation.CREATE_CORPORATE_USER.name())
					.status(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION.name())
					.build());

			mockMvc.perform(get(BASE + "/requests/paginated")
							.param("draw", "3").param("start", "0").param("length", "10")
							.param("status", "PENDING_AUTHORIZATION"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.draw").value(3))
					.andExpect(jsonPath("$.recordsTotal").value(1))
					.andExpect(jsonPath("$.recordsFiltered").value(1))
					.andExpect(jsonPath("$.data[0].id").value(REQUEST_ID))
					.andExpect(jsonPath("$.data[0].operation").value("CREATE_CORPORATE_USER"));
		}

		@Test
		void anAbsentStatusAsksForEverythingRatherThanFailing() throws Exception {

			// The history view opens with no status chosen. A required parameter here would make the
			// default load of the screen a 400.
			when(service.getQueue(isNull(), any())).thenReturn(new PageImpl<>(List.of()));

			mockMvc.perform(get(BASE + "/requests/paginated")
							.param("draw", "1").param("start", "0").param("length", "10"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.data.length()").value(0));

			verify(service).getQueue(isNull(), any());
		}

		@Test
		void thePendingCountIsReportedUnderItsOwnKey() throws Exception {

			when(service.countPending()).thenReturn(7L);

			mockMvc.perform(get(BASE + "/requests/pending/count"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.pending").value(7));
		}
	}
}
