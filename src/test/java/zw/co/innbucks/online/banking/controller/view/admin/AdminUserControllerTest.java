package zw.co.innbucks.online.banking.controller.view.admin;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.core.dto.UserDto;
import zw.co.innbucks.online.banking.domain.mapper.UserMapper;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.GroupService;
import zw.co.innbucks.online.banking.service.RoleService;
import zw.co.innbucks.online.banking.service.impl.UserService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@ExtendWith(MockitoExtension.class)
class AdminUserControllerTest {

	@Mock private UserService userService;
	@Mock private RoleService roleService;
	@Mock private GroupService groupService;
	@Mock private ParticipantService participantService;
	@Mock private UserMapper mapper;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(
				new AdminUserController(userService, roleService, groupService, participantService, mapper)).build();
		MockSecurityContext.setDefaultUser();
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	@Nested
	@DisplayName("GET /admin/users")
	class Index {

		@Test
		void rendersAdminUsersWithCount() throws Exception {
			when(userService.getNumberOfUsers(TestFixtures.PARTICIPANT_ID)).thenReturn(7L);
			when(roleService.getAll()).thenReturn(List.of());

			mockMvc.perform(get("/admin/users"))
					.andExpect(status().isOk())
					.andExpect(view().name("admin/users"))
					.andExpect(model().attribute("numberOfUsers", 7L));
		}
	}

	@Nested
	@DisplayName("GET /admin/users/{userId}")
	class Detail {

		@Test
		void rendersUserDetailsWithRolesModel() throws Exception {
			User user = TestFixtures.user();
			user.setPermissions(Collections.emptySet());
			user.setRoles(Collections.emptySet());

			when(userService.get(user.getId())).thenReturn(Optional.of(user));
			when(roleService.getAll()).thenReturn(List.of());
			when(participantService.get(user.getParticipantId())).thenReturn(Optional.empty());
			when(mapper.mapFromDomain(user)).thenReturn(new UserDto());

			mockMvc.perform(get("/admin/users/" + user.getId()))
					.andExpect(status().isOk())
					.andExpect(view().name("admin/user"))
					.andExpect(model().attributeExists("user"))
					.andExpect(model().attributeExists("allRoles"))
					.andExpect(model().attributeExists("userRoleIds"));
		}

		@Test
		void missingUserRedirectsBackToList() throws Exception {
			when(userService.get("missing")).thenReturn(Optional.empty());

			mockMvc.perform(get("/admin/users/missing"))
					.andExpect(status().is3xxRedirection())
					.andExpect(view().name("redirect:/admin/users"));
		}
	}
}
