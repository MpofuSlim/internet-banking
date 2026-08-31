package zw.co.innbucks.online.banking.controller.api.backoffice;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.core.dto.UserDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateUserDetailsDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateUserPermissionsDto;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.mapper.UserMapper;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.service.BackOfficeChangeRequestService;
import zw.co.innbucks.online.banking.service.impl.UserService;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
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

@ExtendWith(MockitoExtension.class)
class BackOfficeClientUserApiControllerTest {

	@Mock private UserService userService;
	@Mock private UserMapper mapper;
	@Mock private BackOfficeChangeRequestService changeRequestService;

	private MockMvc mockMvc;
	private final ObjectMapper objectMapper = new ObjectMapper();

	@BeforeEach
	void setUp() {
		BackOfficeClientUserApiController controller =
				new BackOfficeClientUserApiController(userService, mapper, changeRequestService);
		mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
	}

	private void stubCapture() throws ValidationException {
		when(changeRequestService.submit(any(), any(), any(), any(), any()))
				.thenReturn(ActionResponseDto.builder().actionId("action-1").build());
	}

	@Nested
	@DisplayName("GET /paginated")
	class GetPaginated {

		@Test
		void unfilteredDelegatesToPagedService() throws Exception {
			User u = TestFixtures.user();
			when(userService.getClientUsersPaged(eq("client-1"), any()))
					.thenReturn(new PageImpl<>(List.of(u)));
			when(mapper.mapFromDomainList(List.of(u))).thenReturn(List.of(new UserDto()));

			mockMvc.perform(get("/api/back-office/client/client-1/user/paginated")
							.param("draw", "1").param("start", "0").param("length", "10"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.draw").value(1))
					.andExpect(jsonPath("$.recordsTotal").value(1));
		}

		@Test
		void searchTermRoutesToSearchService() throws Exception {
			when(userService.searchClientUsers(eq("client-1"), eq("alice"), any()))
					.thenReturn(new PageImpl<>(List.of()));
			when(mapper.mapFromDomainList(List.of())).thenReturn(List.of());

			mockMvc.perform(get("/api/back-office/client/client-1/user/paginated")
							.param("draw", "1").param("start", "0").param("length", "10")
							.param("search", "alice"))
					.andExpect(status().isOk());

			verify(userService).searchClientUsers(eq("client-1"), eq("alice"), any());
		}
	}

	@Nested
	@DisplayName("GET /username-available")
	class UsernameAvailable {

		@Test
		void reportsAvailableUsername() throws Exception {
			when(userService.isUsernameAvailable("janedoe")).thenReturn(true);

			mockMvc.perform(get("/api/back-office/client/client-1/user/username-available")
							.param("username", "janedoe"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.available").value(true));
		}

		@Test
		void reportsTakenUsername() throws Exception {
			when(userService.isUsernameAvailable("janedoe")).thenReturn(false);

			mockMvc.perform(get("/api/back-office/client/client-1/user/username-available")
							.param("username", "janedoe"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.available").value(false));
		}

		// The literal /username-available segment must win over the inherited {id} GET (which 405s),
		// exactly like /paginated does — otherwise the check would route to the disabled generic getter.
		@Test
		void routesToTheCheckNotTheDisabledGenericGet() throws Exception {
			when(userService.isUsernameAvailable(anyString())).thenReturn(true);

			mockMvc.perform(get("/api/back-office/client/client-1/user/username-available")
							.param("username", "janedoe"))
					.andExpect(status().isOk());

			verify(userService).isUsernameAvailable("janedoe");
		}
	}

	@Nested
	@DisplayName("POST /initiatePasswordReset")
	class PasswordReset {

		@Test
		void missingUserIdReturns400() throws Exception {
			mockMvc.perform(post("/api/back-office/client/client-1/user/initiatePasswordReset")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{}"))
					.andExpect(status().isBadRequest());

			verify(userService, never()).initiatePasswordReset(anyString(), anyString());
		}

		// A reset is client-initiated and locks nobody out of anything, so it stays a direct call —
		// holding it for approval would strand a user who cannot sign in.
		@Test
		void validRequestTriggersReset() throws Exception {
			mockMvc.perform(post("/api/back-office/client/client-1/user/initiatePasswordReset")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"userId\":\"user-7\"}"))
					.andExpect(status().isOk());

			verify(userService).initiatePasswordReset("user-7", "client-1");
			verifyNoInteractions(changeRequestService);
		}
	}

	@Nested
	@DisplayName("PUT /status")
	class UpdateStatus {

		// Deactivating a user is captured, not applied: the person keeps their access until a second
		// officer agrees they should lose it.
		@Test
		void capturesTheStatusChangeWithoutApplyingIt() throws Exception {
			when(userService.getClientUser("client-1", "user-1")).thenReturn(Optional.of(TestFixtures.user()));
			stubCapture();

			mockMvc.perform(put("/api/back-office/client/client-1/user/status")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"id\":\"user-1\",\"status\":\"INACTIVE\"}"))
					.andExpect(status().isOk());

			verify(changeRequestService).submit(eq(BackOfficeOperation.CHANGE_USER_STATUS),
					eq("client-1"), eq("user-1"), eq("John Smith"), any());
			verify(userService, never()).updateUserStatus(anyString(), any());
		}
	}

	@Nested
	@DisplayName("PUT /{userId}/details")
	class UpdateDetails {

		@Test
		void capturesTheDetailChangeWithoutApplyingIt() throws Exception {
			UpdateUserDetailsDto req = new UpdateUserDetailsDto();
			req.setFirstName("Jane");
			req.setLastName("Doe");
			req.setEmail("jane@example.com");
			req.setMsisdn("0771234567");
			req.setUsername("janedoe");

			stubCapture();

			mockMvc.perform(put("/api/back-office/client/client-1/user/user-1/details")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(req)))
					.andExpect(status().isOk());

			// The submitted name labels the queue, so a checker reads what the change would make the
			// person, not what the record still says.
			verify(changeRequestService).submit(eq(BackOfficeOperation.UPDATE_USER_DETAILS),
					eq("client-1"), eq("user-1"), eq("Jane Doe"), any(UpdateUserDetailsDto.class));
			verify(userService, never()).updateUserDetails(anyString(), anyString(), any());
		}

		@Test
		void missingRequiredFieldsReturn400() throws Exception {
			UpdateUserDetailsDto req = new UpdateUserDetailsDto();
			// all blank -> every @NotBlank fails

			mockMvc.perform(put("/api/back-office/client/client-1/user/user-1/details")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(req)))
					.andExpect(status().isBadRequest());

			verify(userService, never()).updateUserDetails(anyString(), anyString(), any());
			verifyNoInteractions(changeRequestService);
		}

		@Test
		void invalidEmailReturns400() throws Exception {
			UpdateUserDetailsDto req = new UpdateUserDetailsDto();
			req.setFirstName("Jane");
			req.setLastName("Doe");
			req.setEmail("not-an-email");
			req.setMsisdn("0771234567");
			req.setUsername("janedoe");

			mockMvc.perform(put("/api/back-office/client/client-1/user/user-1/details")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(req)))
					.andExpect(status().isBadRequest());

			verifyNoInteractions(changeRequestService);
		}
	}

	@Nested
	@DisplayName("PUT /{userId}/permissions")
	class UpdatePermissions {

		// A permission set decides what this person may authorise, so the mandate stays as it was until
		// the change is approved.
		@Test
		void capturesThePermissionChangeWithoutApplyingIt() throws Exception {
			UpdateUserPermissionsDto req = new UpdateUserPermissionsDto();
			req.setPermissions(List.of("VIEW_ACCOUNTS"));

			when(userService.getClientUser("client-1", "user-1")).thenReturn(Optional.of(TestFixtures.user()));
			stubCapture();

			mockMvc.perform(put("/api/back-office/client/client-1/user/user-1/permissions")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(req)))
					.andExpect(status().isOk());

			verify(changeRequestService).submit(eq(BackOfficeOperation.UPDATE_USER_PERMISSIONS),
					eq("client-1"), eq("user-1"), eq("John Smith"), any(UpdateUserPermissionsDto.class));
			verify(userService, never()).updateUserPermissions(anyString(), anyString(), any());
		}

		@Test
		void missingPermissionsListReturns400() throws Exception {
			mockMvc.perform(put("/api/back-office/client/client-1/user/user-1/permissions")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{}"))
					.andExpect(status().isBadRequest());

			verifyNoInteractions(changeRequestService);
		}
	}

	@Nested
	@DisplayName("DELETE /{userId}/delete")
	class DeleteUser {

		@Test
		void capturesTheDeletionWithoutRemovingTheUser() throws Exception {
			when(userService.getClientUser("client-1", "user-7")).thenReturn(Optional.of(TestFixtures.user()));
			stubCapture();

			mockMvc.perform(delete("/api/back-office/client/client-1/user/user-7/delete"))
					.andExpect(status().isOk());

			verify(changeRequestService).submit(eq(BackOfficeOperation.DELETE_CORPORATE_USER),
					eq("client-1"), eq("user-7"), eq("John Smith"), isNull());
			verify(userService, never()).deleteUser(anyString(), anyString());
		}

		/**
		 * A user id that is not this client's must be refused at capture. Accepting it would queue a
		 * request that can never apply, naming a person nobody can identify — and the client in the
		 * path is the only thing scoping the call, so a crafted id belonging to another company must
		 * not get as far as a checker's screen.
		 */
		@Test
		void refusesAUserThatDoesNotBelongToThisClient() throws Exception {
			when(userService.getClientUser("client-1", "user-7")).thenReturn(Optional.empty());

			assertThatThrownBy(() -> mockMvc.perform(
					delete("/api/back-office/client/client-1/user/user-7/delete")))
					.hasRootCauseInstanceOf(ValidationException.class)
					.hasRootCauseMessage("That user does not belong to this client");

			verifyNoInteractions(changeRequestService);
		}
	}

	@Nested
	@DisplayName("inherited AbstractApi raw-id CRUD is disabled")
	class GenericCrudDisabled {

		@Test
		void genericGetByIdReturns405() throws Exception {
			mockMvc.perform(get("/api/back-office/client/client-1/user/raw-id-1"))
					.andExpect(status().isMethodNotAllowed());
		}

		@Test
		void genericPutByIdReturns405() throws Exception {
			mockMvc.perform(put("/api/back-office/client/client-1/user/raw-id-1")
							.contentType(MediaType.APPLICATION_JSON).content("{}"))
					.andExpect(status().isMethodNotAllowed());
		}

		// Raw DELETE /{id} (no /delete suffix) must bind the {id} route variable and
		// return a clean 405 — binding the wrong name would 500 before the guard runs.
		@Test
		void genericDeleteByIdReturns405() throws Exception {
			mockMvc.perform(delete("/api/back-office/client/client-1/user/raw-id-1"))
					.andExpect(status().isMethodNotAllowed());

			verify(userService, never()).deleteUser(any(), any());
		}

		// post() created the user and issued their credentials outright. Creation is now captured on
		// the onboarding endpoint, so this route must stay shut rather than remain a way around the
		// approval.
		@Test
		void genericPostReturns405() throws Exception {
			mockMvc.perform(post("/api/back-office/client/client-1/user")
							.contentType(MediaType.APPLICATION_JSON).content("{}"))
					.andExpect(status().isMethodNotAllowed());

			verify(userService, never()).post(any());
			verifyNoInteractions(changeRequestService);
		}
	}
}
