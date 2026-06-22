package zw.co.innbucks.online.banking.controller.api.admin;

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
import zw.co.innbucks.core.dto.UserDto;
import zw.co.innbucks.online.banking.domain.dto.StatusUpdateDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateUserDetailsDto;
import zw.co.innbucks.online.banking.domain.mapper.UserMapper;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.service.impl.UserService;
import zw.co.innbucks.online.banking.support.MockSecurityContextExtension;
import zw.co.innbucks.online.banking.support.TestFixtures;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith({MockitoExtension.class, MockSecurityContextExtension.class})
class AdminUserApiControllerTest {

	@Mock private UserService userService;
	@Mock private UserMapper mapper;

	private MockMvc mockMvc;
	private final ObjectMapper objectMapper = new ObjectMapper();

	@BeforeEach
	void setUp() {
		AdminUserApiController controller = new AdminUserApiController(userService, mapper);
		mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
	}

	private static UpdateUserDetailsDto validRequest() {
		UpdateUserDetailsDto req = new UpdateUserDetailsDto();
		req.setFirstName("Jane");
		req.setLastName("Doe");
		req.setEmail("jane@example.com");
		req.setMsisdn("0771234567");
		req.setUsername("janedoe");
		return req;
	}

	@Nested
	@DisplayName("PUT /{userId}/details")
	class UpdateDetails {

		// IDOR fix: the endpoint must scope the target to the CALLER's participant, never the
		// victim's. The old code fetched the user unscoped (userService.get(userId)) and passed
		// that user's own participantId back into the service — a tautological tenant guard that
		// let an admin of participant A edit the email/msisdn (2FA & reset delivery) of a user in
		// participant B. The service 404s via findFirstByParticipantIdAndId for the caller's id.
		@Test
		void scopesToCallerParticipantAndSkipsTheUnscopedFetch() throws Exception {
			// MockSecurityContextExtension installs the default user; its participant is the caller.
			User updated = TestFixtures.user();
			when(userService.updateUserDetails(eq(TestFixtures.PARTICIPANT_ID), eq("victim-user"), any()))
					.thenReturn(updated);
			when(mapper.mapFromDomain(updated)).thenReturn(new UserDto());

			mockMvc.perform(put("/api/admin/user/victim-user/details")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(validRequest())))
					.andExpect(status().isOk());

			// Scoped to the caller's participant, not the target's.
			verify(userService).updateUserDetails(eq(TestFixtures.PARTICIPANT_ID), eq("victim-user"), any());
			// The unscoped, cross-tenant pre-fetch (the IDOR source) is gone.
			verify(userService, never()).get(anyString());
		}

		@Test
		void blankRequiredFieldsReturn400AndNeverCallService() throws Exception {
			mockMvc.perform(put("/api/admin/user/victim-user/details")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(new UpdateUserDetailsDto())))
					.andExpect(status().isBadRequest());

			verify(userService, never()).updateUserDetails(anyString(), anyString(), any());
		}
	}

	@Nested
	@DisplayName("inherited AbstractApi raw-id CRUD is disabled")
	class GenericCrudDisabled {

		// The generic by-id get/put/delete have no tenant scope; they must 405 so all access goes
		// through the participant-scoped endpoints.
		@Test
		void genericGetByIdReturns405AndNeverHitsService() throws Exception {
			mockMvc.perform(get("/api/admin/user/raw-id-1"))
					.andExpect(status().isMethodNotAllowed());
			verify(userService, never()).get(anyString());
		}

		@Test
		void genericPutByIdReturns405() throws Exception {
			mockMvc.perform(put("/api/admin/user/raw-id-1")
							.contentType(MediaType.APPLICATION_JSON).content("{}"))
					.andExpect(status().isMethodNotAllowed());
		}

		@Test
		void genericDeleteByIdReturns405() throws Exception {
			mockMvc.perform(delete("/api/admin/user/raw-id-1"))
					.andExpect(status().isMethodNotAllowed());
		}
	}

	@Nested
	@DisplayName("PUT /{userId}/status")
	class UpdateStatus {

		@Test
		void bindsThePathUserIdOntoTheRequestNotTheBodyId() throws Exception {
			// body carries a different id — the {userId} path variable must win.
			mockMvc.perform(put("/api/admin/user/path-user/status")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"id\":\"body-user\",\"status\":\"ACTIVE\"}"))
					.andExpect(status().isOk());

			ArgumentCaptor<StatusUpdateDto> captor = ArgumentCaptor.forClass(StatusUpdateDto.class);
			verify(userService).updateUserStatus(eq(TestFixtures.PARTICIPANT_ID), captor.capture());
			assertThat(captor.getValue().getId()).isEqualTo("path-user");
		}
	}
}
