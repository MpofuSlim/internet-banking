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
import zw.co.innbucks.online.banking.domain.dto.ProfileAccessChangeDto;
import zw.co.innbucks.online.banking.domain.dto.ProfileAccessDto;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.service.BackOfficeChangeRequestService;
import zw.co.innbucks.online.banking.service.UserProfileAccessService;
import zw.co.innbucks.online.banking.util.ResponseCodes;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * All four profile-access mutations capture a change instead of applying one. A profile link is what
 * lets somebody act — and move money — at a company they do not belong to, so granting, re-mandating,
 * suspending and revoking one each wait for a second officer.
 *
 * <p>The thing worth pinning here is where each id comes from. The link id is a PATH variable (the
 * record being changed) while the user it belongs to is a different path variable folded into the
 * payload, and the client the call was authorised on is a third. Swap any two and the approved
 * handler acts on the wrong record — silently, months later, with an approval already spent on it.
 */
@ExtendWith(MockitoExtension.class)
class BackOfficeProfileAccessApiControllerTest {

	private static final String CLIENT_ID = "client-1";
	private static final String USER_ID   = "user-1";
	private static final String LINK_ID   = "link-1";
	private static final String BASE      =
			"/api/back-office/client/" + CLIENT_ID + "/user/" + USER_ID + "/profile-access";

	@Mock private UserProfileAccessService       profileAccessService;
	@Mock private BackOfficeChangeRequestService changeRequestService;

	private MockMvc mockMvc;

	private final ObjectMapper objectMapper = new ObjectMapper();

	@BeforeEach
	void setUp() {

		mockMvc = MockMvcBuilders.standaloneSetup(
				new BackOfficeProfileAccessApiController(profileAccessService, changeRequestService)).build();
	}

	private void stubCapture() throws ValidationException {

		when(changeRequestService.submit(any(), any(), any(), any(), any()))
				.thenReturn(ActionResponseDto.builder()
						.actionId("request-1")
						.responseCode(ResponseCodes.TRAN_PENDING_AUTHORIZATION)
						.build());
	}

	/** The payload the endpoint built, as the handler will read it back. */
	private ProfileAccessChangeDto capturedPayload() throws ValidationException {

		ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
		verify(changeRequestService).submit(any(), any(), any(), any(), payload.capture());

		assertThat(payload.getValue()).isInstanceOf(ProfileAccessChangeDto.class);
		return (ProfileAccessChangeDto) payload.getValue();
	}

	@Nested
	@DisplayName("reads are not captured")
	class Reads {

		// A read changes nothing, so it goes straight to the service — holding it for approval would
		// mean nobody could see a mandate without a second officer agreeing they may.
		@Test
		void listingAccessGoesStraightToTheService() throws Exception {

			when(profileAccessService.getProfileAccess(USER_ID))
					.thenReturn(List.of(ProfileAccessDto.builder().linkId(LINK_ID).build()));

			mockMvc.perform(get(BASE))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$[0].linkId").value(LINK_ID));

			verifyNoInteractions(changeRequestService);
		}
	}

	@Nested
	@DisplayName("POST / — grant access to another profile")
	class Grant {

		@Test
		void capturesTheGrantWithNoTargetBecauseNoLinkExistsYet() throws Exception {

			stubCapture();

			mockMvc.perform(post(BASE)
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"participantId\":\"profile-9\",\"permissions\":[\"ACCOUNT_BALANCE\"]}"))
					.andExpect(status().isOk());

			// Null target on purpose: there is no link to hold one-in-flight against, and two grants
			// for one user are two different profiles — legitimate parallel work.
			verify(changeRequestService).submit(eq(BackOfficeOperation.GRANT_PROFILE_ACCESS),
					eq(CLIENT_ID), isNull(), eq("profile-9"), any(ProfileAccessChangeDto.class));
			verify(profileAccessService, never()).grantAccess(anyString(), anyString(), any());
		}

		/**
		 * The user comes off the PATH the call was authorised on, never the body — the request names
		 * only the profile being granted, so a payload cannot redirect the grant to somebody else.
		 */
		@Test
		void foldsThePathUserAndTheRequestedMandateIntoThePayload() throws Exception {

			stubCapture();

			mockMvc.perform(post(BASE)
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"participantId\":\"profile-9\",\"permissions\":[\"ACCOUNT_BALANCE\",\"TRANSFER\"]}"))
					.andExpect(status().isOk());

			ProfileAccessChangeDto payload = capturedPayload();
			assertThat(payload.getUserId()).isEqualTo(USER_ID);
			assertThat(payload.getParticipantId()).isEqualTo("profile-9");
			assertThat(payload.getPermissions()).containsExactly("ACCOUNT_BALANCE", "TRANSFER");
			assertThat(payload.getLinkId()).isNull();
		}

		@Test
		void aGrantNamingNoProfileIsRefusedBeforeItIsCaptured() throws Exception {

			mockMvc.perform(post(BASE)
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"permissions\":[]}"))
					.andExpect(status().isBadRequest());

			verifyNoInteractions(changeRequestService);
		}
	}

	@Nested
	@DisplayName("PUT /{linkId}/permissions — re-mandate one link")
	class UpdatePermissions {

		@Test
		void capturesAgainstTheLinkInThePath() throws Exception {

			stubCapture();

			mockMvc.perform(put(BASE + "/" + LINK_ID + "/permissions")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"permissions\":[\"ACCOUNT_BALANCE\"]}"))
					.andExpect(status().isOk());

			verify(changeRequestService).submit(eq(BackOfficeOperation.UPDATE_PROFILE_ACCESS_PERMISSIONS),
					eq(CLIENT_ID), eq(LINK_ID), eq(LINK_ID), any(ProfileAccessChangeDto.class));
			verify(profileAccessService, never()).updateAccess(anyString(), anyString(), any());
		}

		@Test
		void carriesBothTheUserAndTheLinkThroughToTheHandler() throws Exception {

			stubCapture();

			mockMvc.perform(put(BASE + "/" + LINK_ID + "/permissions")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"permissions\":[\"ACCOUNT_BALANCE\"]}"))
					.andExpect(status().isOk());

			// The handler needs BOTH: it looks the link up through the user's own access list, so a
			// payload carrying only the link id would leave it with nothing to search.
			ProfileAccessChangeDto payload = capturedPayload();
			assertThat(payload.getUserId()).isEqualTo(USER_ID);
			assertThat(payload.getLinkId()).isEqualTo(LINK_ID);
			assertThat(payload.getPermissions()).containsExactly("ACCOUNT_BALANCE");
		}

		@Test
		void aMissingPermissionsListIsRefusedBeforeItIsCaptured() throws Exception {

			mockMvc.perform(put(BASE + "/" + LINK_ID + "/permissions")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{}"))
					.andExpect(status().isBadRequest());

			verifyNoInteractions(changeRequestService);
		}
	}

	@Nested
	@DisplayName("PUT /{linkId}/status — suspend or restore one link")
	class UpdateStatus {

		@Test
		void capturesASuspension() throws Exception {

			stubCapture();

			mockMvc.perform(put(BASE + "/" + LINK_ID + "/status")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"active\":false}"))
					.andExpect(status().isOk());

			verify(changeRequestService).submit(eq(BackOfficeOperation.CHANGE_PROFILE_ACCESS_STATUS),
					eq(CLIENT_ID), eq(LINK_ID), eq(LINK_ID), any(ProfileAccessChangeDto.class));
			verify(profileAccessService, never()).setAccessActive(anyString(), anyString(), anyBoolean());

			assertThat(capturedPayload().getActive()).isFalse();
		}

		// Restoring carries the same operation with the flag the other way; the handler reads the flag,
		// not the operation, so both directions must reach it intact.
		@Test
		void capturesARestore() throws Exception {

			stubCapture();

			mockMvc.perform(put(BASE + "/" + LINK_ID + "/status")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"active\":true}"))
					.andExpect(status().isOk());

			assertThat(capturedPayload().getActive()).isTrue();
		}
	}

	@Nested
	@DisplayName("DELETE /{linkId} — revoke a link")
	class Revoke {

		@Test
		void capturesTheRevocationWithoutRemovingTheLink() throws Exception {

			stubCapture();

			mockMvc.perform(delete(BASE + "/" + LINK_ID))
					.andExpect(status().isOk());

			verify(changeRequestService).submit(eq(BackOfficeOperation.REVOKE_PROFILE_ACCESS),
					eq(CLIENT_ID), eq(LINK_ID), eq(LINK_ID), any(ProfileAccessChangeDto.class));
			verify(profileAccessService, never()).revokeAccess(anyString(), anyString());

			// A revoke has no values of its own — just who and which link.
			ProfileAccessChangeDto payload = capturedPayload();
			assertThat(payload.getUserId()).isEqualTo(USER_ID);
			assertThat(payload.getLinkId()).isEqualTo(LINK_ID);
			assertThat(payload.getPermissions()).isNull();
			assertThat(payload.getActive()).isNull();
		}
	}

	@Nested
	@DisplayName("the service's verdict reaches the browser unchanged")
	class ResponsePassThrough {

		/**
		 * "003" means captured and waiting; "00" means dual control is switched off and the change
		 * applied inline. The browser branches on exactly this code, so a controller that normalised
		 * it would tell a maker their change had taken effect when it is sitting in a queue.
		 */
		@Test
		void pendingCapturesAnswer003() throws Exception {

			stubCapture();

			mockMvc.perform(delete(BASE + "/" + LINK_ID))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.responseCode").value(ResponseCodes.TRAN_PENDING_AUTHORIZATION));
		}

		@Test
		void inlineApplicationAnswers00() throws Exception {

			when(changeRequestService.submit(any(), any(), any(), any(), any()))
					.thenReturn(ActionResponseDto.builder()
							.responseCode(ResponseCodes.SUCCESS)
							.resourceId(LINK_ID)
							.build());

			mockMvc.perform(delete(BASE + "/" + LINK_ID))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.responseCode").value(ResponseCodes.SUCCESS))
					.andExpect(jsonPath("$.resourceId").value(LINK_ID));

			// Even applied inline, the call goes THROUGH the change request service — the flag is read
			// server-side there, never by the endpoint, so there is no second code path to drift.
			verify(changeRequestService).submit(eq(BackOfficeOperation.REVOKE_PROFILE_ACCESS),
					eq(CLIENT_ID), eq(LINK_ID), eq(LINK_ID), any());
			verify(profileAccessService, never()).revokeAccess(anyString(), anyString());
		}
	}
}
