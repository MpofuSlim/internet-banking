package zw.co.innbucks.online.banking.controller.api.backoffice;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.IndividualOnboardingDto;
import zw.co.innbucks.online.banking.domain.dto.StatusUpdateDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateClientDetailsDto;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.service.BackOfficeChangeRequestService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.impl.UserService;
import zw.co.innbucks.online.banking.support.TestFixtures;
import zw.co.innbucks.online.banking.util.ResponseCodes;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Every individual (retail) mutation now CAPTURES a change instead of applying one, and this
 * controller carries no method-level authorization — the SecurityConfig URL rules are the whole
 * gate. What is left for these tests to pin is the other half: that each endpoint hands the change
 * request service the right operation, the right client and target, and the payload the handler
 * will later read back.
 *
 * <p>Getting the target wrong is not a cosmetic bug. The clientId and targetId a capture stores are
 * what the approved handler acts on months later, so an endpoint that reads the target out of the
 * body instead of the path it was authorised on would let a crafted request change a record the
 * maker was never entitled to touch.
 */
@ExtendWith(MockitoExtension.class)
class BackOfficeIndividualApiControllerTest {

	private static final String CLIENT_ID = "individual-1";
	private static final String USER_ID   = "user-1";

	@Mock private BackOfficeChangeRequestService changeRequestService;
	@Mock private ParticipantService             participantService;
	@Mock private UserService                    userService;

	private MockMvc mockMvc;

	private final ObjectMapper objectMapper = new ObjectMapper();

	@BeforeEach
	void setUp() {

		mockMvc = MockMvcBuilders.standaloneSetup(new BackOfficeIndividualApiController(
				changeRequestService, participantService, userService)).build();
	}

	/** The pending shape: captured, nothing applied, "003" back to the browser. */
	private void stubCapture() throws ValidationException {

		when(changeRequestService.submit(any(), any(), any(), any(), any()))
				.thenReturn(ActionResponseDto.builder()
						.actionId("request-1")
						.responseCode(ResponseCodes.TRAN_PENDING_AUTHORIZATION)
						.build());
	}

	private void individualExists() {

		when(participantService.isIndividual(CLIENT_ID)).thenReturn(true);
	}

	private void userBelongsToTheIndividual() {

		when(userService.getClientUser(CLIENT_ID, USER_ID)).thenReturn(Optional.of(TestFixtures.user()));
	}

	private static UpdateClientDetailsDto details() {

		UpdateClientDetailsDto request = new UpdateClientDetailsDto();
		request.setName("Jane Doe");
		request.setEmail("jane@example.com");
		request.setAuthType(AuthType.SIMPLE);
		request.setTwoFactorAuthEnabled(true);
		request.setRtgsStpEnabled(false);
		return request;
	}

	private static IndividualOnboardingDto onboarding() {

		IndividualOnboardingDto request = new IndividualOnboardingDto();
		request.setFirstName("Jane");
		request.setLastName("Doe");
		request.setEmail("jane@example.com");
		request.setMsisdn("263771234567");
		request.setUsername("jane.doe");
		request.setTransactionConfirmationEnabled(true);
		return request;
	}

	@Nested
	@DisplayName("POST / — onboard an individual")
	class Onboard {

		/**
		 * The whole call is captured, unlike the corporate shell: this one create makes the profile,
		 * its single login AND emails that person their credentials, so nothing here is inert enough
		 * to run before a second officer has seen it.
		 */
		@Test
		void capturesTheOnboardingWithoutCreatingAnything() throws Exception {

			stubCapture();

			mockMvc.perform(post("/api/back-office/individual")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(onboarding())))
					.andExpect(status().isOk());

			// No client exists yet, so both the client and the target are null — the create IS what
			// brings them into being.
			verify(changeRequestService).submit(eq(BackOfficeOperation.CREATE_INDIVIDUAL_CLIENT),
					isNull(), isNull(), eq("Jane Doe"), any(IndividualOnboardingDto.class));
			verifyNoInteractions(participantService);
		}

		@Test
		void submitsThePayloadTheHandlerWillReadBack() throws Exception {

			stubCapture();

			mockMvc.perform(post("/api/back-office/individual")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(onboarding())))
					.andExpect(status().isOk());

			ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
			verify(changeRequestService).submit(any(), any(), any(), any(), payload.capture());

			assertThat(payload.getValue()).isInstanceOf(IndividualOnboardingDto.class);
			IndividualOnboardingDto captured = (IndividualOnboardingDto) payload.getValue();
			assertThat(captured.getUsername()).isEqualTo("jane.doe");
			assertThat(captured.getEmail()).isEqualTo("jane@example.com");
			assertThat(captured.getMsisdn()).isEqualTo("263771234567");
		}

		@Test
		void anInvalidOnboardingIsRefusedBeforeItIsCaptured() throws Exception {

			IndividualOnboardingDto request = onboarding();
			request.setUsername("no");   // below the 5-character floor CredentialServiceImpl enforces

			mockMvc.perform(post("/api/back-office/individual")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(request)))
					.andExpect(status().isBadRequest());

			verifyNoInteractions(changeRequestService);
		}
	}

	@Nested
	@DisplayName("GET /username-available")
	class UsernameAvailable {

		// A read, and the only endpoint here that is not captured — there is nothing to approve.
		@Test
		void answersFromTheUserServiceWithoutCapturingAnything() throws Exception {

			when(userService.isUsernameAvailable("jane.doe")).thenReturn(false);

			mockMvc.perform(get("/api/back-office/individual/username-available")
							.param("username", "jane.doe"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.available").value(false));

			verifyNoInteractions(changeRequestService);
		}
	}

	@Nested
	@DisplayName("PUT /{clientId}/details")
	class UpdateDetails {

		@Test
		void capturesTheDetailChangeAgainstTheClientInThePath() throws Exception {

			individualExists();
			stubCapture();

			mockMvc.perform(put("/api/back-office/individual/" + CLIENT_ID + "/details")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(details())))
					.andExpect(status().isOk());

			// A participant is its own target, and the operation is the SAME one the corporate screen
			// captures — which kind of participant it is makes no difference to what must be checked.
			verify(changeRequestService).submit(eq(BackOfficeOperation.UPDATE_CLIENT_DETAILS),
					eq(CLIENT_ID), eq(CLIENT_ID), eq("Jane Doe"), any(UpdateClientDetailsDto.class));
			verify(participantService, never()).updateClientDetails(any(), any());
		}

		/**
		 * A corporate id on this endpoint must be refused. The individual endpoints exist precisely so
		 * that INDIVIDUALS_MANAGE cannot reach a corporate — without the type assertion, the split
		 * this controller was created to keep would be a URL convention and nothing more.
		 */
		@Test
		void refusesAClientThatIsNotAnIndividual() {

			when(participantService.isIndividual(CLIENT_ID)).thenReturn(false);

			assertThatThrownBy(() -> mockMvc.perform(
					put("/api/back-office/individual/" + CLIENT_ID + "/details")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(details()))))
					.hasRootCauseInstanceOf(ValidationException.class);

			verifyNoInteractions(changeRequestService);
		}

		@Test
		void anInvalidBodyIsRefusedBeforeItIsCaptured() throws Exception {

			UpdateClientDetailsDto request = details();
			request.setEmail("not-an-email");

			mockMvc.perform(put("/api/back-office/individual/" + CLIENT_ID + "/details")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(request)))
					.andExpect(status().isBadRequest());

			verifyNoInteractions(changeRequestService);
		}
	}

	@Nested
	@DisplayName("PUT /{clientId}/status")
	class UpdateProfileStatus {

		@Test
		void capturesTheProfileStatusChangeWithoutApplyingIt() throws Exception {

			individualExists();
			stubCapture();

			mockMvc.perform(put("/api/back-office/individual/" + CLIENT_ID + "/status")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"status\":\"INACTIVE\"}"))
					.andExpect(status().isOk());

			// The queue label is the status being asked for, so the checker reads what the change
			// would DO rather than what the record still says.
			verify(changeRequestService).submit(eq(BackOfficeOperation.CHANGE_CLIENT_STATUS),
					eq(CLIENT_ID), eq(CLIENT_ID), eq("INACTIVE"), any(StatusUpdateDto.class));
			verify(participantService, never()).changeActiveStatus(any(), anyBoolean());
		}
	}

	@Nested
	@DisplayName("PUT /{clientId}/user/status")
	class UpdateUserStatus {

		/**
		 * The target is the USER, not the profile — an individual's login and its participant are two
		 * records, and the handler acts on whichever id the capture stored.
		 */
		@Test
		void capturesAgainstTheUserNamedInTheBody() throws Exception {

			individualExists();
			userBelongsToTheIndividual();
			stubCapture();

			mockMvc.perform(put("/api/back-office/individual/" + CLIENT_ID + "/user/status")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"id\":\"" + USER_ID + "\",\"status\":\"INACTIVE\"}"))
					.andExpect(status().isOk());

			verify(changeRequestService).submit(eq(BackOfficeOperation.CHANGE_USER_STATUS),
					eq(CLIENT_ID), eq(USER_ID), eq("INACTIVE"), any(StatusUpdateDto.class));
			verify(userService, never()).updateUserStatus(any(), any());
		}

		/**
		 * The user id arrives in the BODY while the client comes off the authorised path, so a crafted
		 * id belonging to somebody else's profile must be refused at capture — otherwise it reaches a
		 * checker's screen described as this individual's own login.
		 */
		@Test
		void refusesAUserThatBelongsToAnotherProfile() {

			individualExists();
			when(userService.getClientUser(CLIENT_ID, "someone-elses-user")).thenReturn(Optional.empty());

			assertThatThrownBy(() -> mockMvc.perform(
					put("/api/back-office/individual/" + CLIENT_ID + "/user/status")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"id\":\"someone-elses-user\",\"status\":\"INACTIVE\"}")))
					.hasRootCauseInstanceOf(ValidationException.class);

			verifyNoInteractions(changeRequestService);
		}
	}

	@Nested
	@DisplayName("DELETE /{clientId}")
	class DeleteProfile {

		@Test
		void capturesTheDeletionWithoutRemovingAnything() throws Exception {

			individualExists();
			stubCapture();

			mockMvc.perform(delete("/api/back-office/individual/" + CLIENT_ID))
					.andExpect(status().isOk());

			// A deletion carries no payload and no display name — the handler's snapshot is what proves
			// the profile being removed is still the one the maker looked at.
			verify(changeRequestService).submit(eq(BackOfficeOperation.DELETE_INDIVIDUAL_PROFILE),
					eq(CLIENT_ID), eq(CLIENT_ID), isNull(), isNull());
		}

		/**
		 * Refused at capture, like every other mutation here. Every rule that decides whether a profile
		 * may go lives in the service that applies it, so a deletion captured against a corporate (or a
		 * junk id) would otherwise reach the checker and die "approved but not applied".
		 */
		@Test
		void refusesAClientThatIsNotAnIndividual() {

			when(participantService.isIndividual(CLIENT_ID)).thenReturn(false);

			assertThatThrownBy(() -> mockMvc.perform(delete("/api/back-office/individual/" + CLIENT_ID)))
					.hasRootCauseInstanceOf(ValidationException.class);

			verifyNoInteractions(changeRequestService);
		}
	}

	@Nested
	@DisplayName("the service's verdict reaches the browser unchanged")
	class ResponsePassThrough {

		/**
		 * With dual control ON the capture answers "003" (pending) and with it OFF the same call
		 * applies inline and answers "00". The browser branches on exactly this code, so a controller
		 * that normalised it would leave the maker told their change had applied when it is queued.
		 */
		@Test
		void pendingCapturesAnswer003() throws Exception {

			individualExists();
			stubCapture();

			mockMvc.perform(delete("/api/back-office/individual/" + CLIENT_ID))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.responseCode").value(ResponseCodes.TRAN_PENDING_AUTHORIZATION));
		}

		@Test
		void inlineApplicationAnswers00() throws Exception {

			individualExists();
			when(changeRequestService.submit(any(), any(), any(), any(), any()))
					.thenReturn(ActionResponseDto.builder()
							.responseCode(ResponseCodes.SUCCESS)
							.resourceId(CLIENT_ID)
							.build());

			mockMvc.perform(delete("/api/back-office/individual/" + CLIENT_ID))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.responseCode").value(ResponseCodes.SUCCESS))
					.andExpect(jsonPath("$.resourceId").value(CLIENT_ID));
		}
	}
}
