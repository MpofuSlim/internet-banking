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
import zw.co.innbucks.core.dto.UserDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateUserDetailsDto;
import zw.co.innbucks.online.banking.domain.mapper.UserMapper;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.service.impl.UserService;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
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

	private MockMvc mockMvc;
	private final ObjectMapper objectMapper = new ObjectMapper();

	@BeforeEach
	void setUp() {
		BackOfficeClientUserApiController controller = new BackOfficeClientUserApiController(userService, mapper);
		mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
	}

	@Nested
	@DisplayName("GET /all")
	class GetAll {

		@Test
		void returnsClientUsersList() throws Exception {
			User u = TestFixtures.user();
			when(userService.getClientUsers("client-1")).thenReturn(List.of(u));
			when(mapper.mapFromDomainList(List.of(u))).thenReturn(List.of(new UserDto()));

			mockMvc.perform(get("/api/back-office/client/client-1/user/all"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$", org.hamcrest.Matchers.hasSize(1)));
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

		@Test
		void validRequestTriggersReset() throws Exception {
			mockMvc.perform(post("/api/back-office/client/client-1/user/initiatePasswordReset")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"userId\":\"user-7\"}"))
					.andExpect(status().isOk());

			verify(userService).initiatePasswordReset("user-7", "client-1");
		}
	}

	@Nested
	@DisplayName("PUT /{userId}/details")
	class UpdateDetails {

		@Test
		void validBodyUpdatesAndReturnsDto() throws Exception {
			UpdateUserDetailsDto req = new UpdateUserDetailsDto();
			req.setFirstName("Jane");
			req.setLastName("Doe");
			req.setEmail("jane@example.com");
			req.setMsisdn("0771234567");
			req.setUsername("janedoe");

			User updated = TestFixtures.user();
			when(userService.updateUserDetails(eq("client-1"), eq("user-1"), any())).thenReturn(updated);
			when(mapper.mapFromDomain(updated)).thenReturn(new UserDto());

			mockMvc.perform(put("/api/back-office/client/client-1/user/user-1/details")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(req)))
					.andExpect(status().isOk());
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
		}
	}

	@Nested
	@DisplayName("DELETE /{userId}/delete")
	class DeleteUser {

		@Test
		void deletesUserAndReturns204() throws Exception {
			mockMvc.perform(delete("/api/back-office/client/client-1/user/user-7/delete"))
					.andExpect(status().isNoContent());

			verify(userService).deleteUser("client-1", "user-7");
		}
	}
}
