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

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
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

		/**
		 * Approval tiers and individual onboarding are captured on their OWN screens' existing
		 * endpoints (covered by those controllers' tests), which reroute through the same service.
		 * A second, unused route to the same operation is a second thing to secure and a second thing
		 * to keep in step, so this controller deliberately offers neither.
		 */
		@Test
		void offersNoSecondRouteToOperationsCapturedElsewhere() throws Exception {

			mockMvc.perform(post(BASE + "/client/client-1/approval-tiers")
							.contentType(MediaType.APPLICATION_JSON).content("{\"tiers\":[]}"))
					.andExpect(status().isNotFound());

			mockMvc.perform(post(BASE + "/individual")
							.contentType(MediaType.APPLICATION_JSON).content("{}"))
					.andExpect(status().isNotFound());

			verifyNoInteractions(service);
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
			when(service.getQueue(eq(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION), isNull(), isNull(),
					isNull(), isNull(), any()))
					.thenReturn(new PageImpl<>(List.of(row)));
			// Rendered through the BATCHED mapping: resolving the maker's name row by row is a query
			// per row on the busiest read in this subsystem, and nothing caches it.
			when(service.toDtos(List.of(row))).thenReturn(List.of(BackOfficeChangeRequestDto.builder()
					.id(REQUEST_ID)
					.operation(BackOfficeOperation.CREATE_CORPORATE_USER.name())
					.status(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION.name())
					.build()));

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
			when(service.getQueue(isNull(), isNull(), isNull(), isNull(), isNull(), any()))
					.thenReturn(new PageImpl<>(List.of()));

			mockMvc.perform(get(BASE + "/requests/paginated")
							.param("draw", "1").param("start", "0").param("length", "10"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.data.length()").value(0));

			verify(service).getQueue(isNull(), isNull(), isNull(), isNull(), isNull(), any());
		}

		/**
		 * Arriving from a client's own page must land on THAT client's changes. Without the filter the
		 * badge saying "3 changes awaiting approval" opened a queue of every client's pending work and
		 * left the officer to find the three — a link that does not deliver what it counted.
		 */
		@Test
		void theQueueNarrowsToOneClientWhenAsked() throws Exception {

			when(service.getQueue(eq(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION),
					eq("client-1"), isNull(), isNull(), isNull(), any()))
					.thenReturn(new PageImpl<>(List.of()));

			mockMvc.perform(get(BASE + "/requests/paginated")
							.param("draw", "1").param("start", "0").param("length", "10")
							.param("status", "PENDING_AUTHORIZATION")
							.param("clientId", "client-1"))
					.andExpect(status().isOk());

			verify(service).getQueue(eq(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION),
					eq("client-1"), isNull(), isNull(), isNull(), any());
		}

		/**
		 * Every control on the filter bar has to reach the service, and the DATES have to arrive as
		 * dates. A silently dropped parameter here does not fail — it returns the unfiltered queue, so
		 * the officer sees a plausible list that simply ignored what they asked for.
		 */
		@Test
		void theWholeFilterBarReachesTheService() throws Exception {

			when(service.getQueue(eq(BackOfficeChangeRequestStatus.FAILED), eq("client-1"), eq("acme"),
					eq(LocalDate.of(2026, 3, 1)), eq(LocalDate.of(2026, 3, 31)), any()))
					.thenReturn(new PageImpl<>(List.of()));

			mockMvc.perform(get(BASE + "/requests/paginated")
							.param("draw", "1").param("start", "0").param("length", "10")
							.param("status", "FAILED")
							.param("clientId", "client-1")
							.param("search", "acme")
							.param("from", "2026-03-01")
							.param("to", "2026-03-31"))
					.andExpect(status().isOk());

			verify(service).getQueue(eq(BackOfficeChangeRequestStatus.FAILED), eq("client-1"), eq("acme"),
					eq(LocalDate.of(2026, 3, 1)), eq(LocalDate.of(2026, 3, 31)), any());
		}

		@Test
		void thePendingCountIsReportedUnderItsOwnKey() throws Exception {

			when(service.countPending()).thenReturn(7L);
			when(service.countFailed()).thenReturn(0L);

			mockMvc.perform(get(BASE + "/requests/pending/count"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.pending").value(7));
		}

		/**
		 * Both header numbers ride one response. They mean opposite things — one is work waiting for a
		 * checker, the other is work nobody is waiting on any more — so a screen that read the wrong
		 * key would either raise an alarm about a healthy queue or stay silent about a client record
		 * that was never changed.
		 */
		@Test
		void theNotAppliedCountRidesTheSameResponseUnderItsOwnKey() throws Exception {

			when(service.countPending()).thenReturn(7L);
			when(service.countFailed()).thenReturn(3L);

			mockMvc.perform(get(BASE + "/requests/pending/count"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.pending").value(7))
					.andExpect(jsonPath("$.failed").value(3));
		}

		@Test
		void aClientsOutstandingChangesAreReadForThatClientAlone() throws Exception {

			// The client id comes off the URL the caller was authorised on. Take it from anywhere else
			// and one client's page reports another's outstanding work.
			when(service.getOpenAndFailedForClient("client-1")).thenReturn(List.of(
					BackOfficeChangeRequestDto.builder()
							.id(REQUEST_ID)
							.operation(BackOfficeOperation.CREATE_CORPORATE_USER.name())
							.status(BackOfficeChangeRequestStatus.FAILED.name())
							.failureMessage("Username already exists")
							.build()));

			mockMvc.perform(get(BASE + "/requests/for-client/client-1"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.length()").value(1))
					.andExpect(jsonPath("$[0].failureMessage").value("Username already exists"));

			verify(service).getOpenAndFailedForClient("client-1");
		}
	}
}
