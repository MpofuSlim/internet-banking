package zw.co.innbucks.online.banking.controller.api.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.domain.dto.RoleDto;
import zw.co.innbucks.online.banking.domain.mapper.RoleMapper;
import zw.co.innbucks.online.banking.domain.model.Role;
import zw.co.innbucks.online.banking.service.RoleService;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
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
class AdminRoleApiControllerTest {

	private static final ObjectMapper JSON = new ObjectMapper();

	@Mock private RoleService service;
	@Mock private RoleMapper mapper;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new AdminRoleApiController(service, mapper)).build();
	}

	private RoleDto roleDto() {
		return RoleDto.builder()
				.name("Payments Clerk")
				.description("Handles payments")
				.permissions(List.of("BATCH_VIEW", "BATCH_INITIATE"))
				.build();
	}

	@Nested
	class CreateRole {

		@Test
		void createsRoleAndResolvesPermissions() throws Exception {
			when(mapper.mapToDomain(any(RoleDto.class))).thenReturn(new Role());
			when(service.create(any(Role.class))).thenReturn(new Role());
			when(mapper.mapFromDomain(any(Role.class))).thenReturn(roleDto());

			mockMvc.perform(post("/api/admin/role")
							.contentType(MediaType.APPLICATION_JSON)
							.content(JSON.writeValueAsString(roleDto())))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.name").value("Payments Clerk"));

			verify(service).resolvePermissions(List.of("BATCH_VIEW", "BATCH_INITIATE"));
			verify(service).create(any(Role.class));
		}

		@Test
		void rejectsMissingName() throws Exception {
			RoleDto invalid = roleDto();
			invalid.setName(" ");

			mockMvc.perform(post("/api/admin/role")
							.contentType(MediaType.APPLICATION_JSON)
							.content(JSON.writeValueAsString(invalid)))
					.andExpect(status().isBadRequest());

			verify(service, never()).create(any());
		}

		@Test
		void rejectsEmptyPermissions() throws Exception {
			RoleDto invalid = roleDto();
			invalid.setPermissions(List.of());

			mockMvc.perform(post("/api/admin/role")
							.contentType(MediaType.APPLICATION_JSON)
							.content(JSON.writeValueAsString(invalid)))
					.andExpect(status().isBadRequest());

			verify(service, never()).create(any());
		}
	}

	@Nested
	class UpdateRole {

		@Test
		void updatesRoleUnderPathId() throws Exception {
			Role mapped = new Role();
			when(mapper.mapToDomain(any(RoleDto.class))).thenReturn(mapped);
			when(service.update(any(Role.class))).thenReturn(mapped);
			when(mapper.mapFromDomain(any(Role.class))).thenReturn(roleDto());

			mockMvc.perform(put("/api/admin/role/role-9")
							.contentType(MediaType.APPLICATION_JSON)
							.content(JSON.writeValueAsString(roleDto())))
					.andExpect(status().isOk());

			org.assertj.core.api.Assertions.assertThat(mapped.getId()).isEqualTo("role-9");
			verify(service).resolvePermissions(anyList());
		}
	}

	@Nested
	class DeleteRole {

		@Test
		void delegatesDeleteToService() throws Exception {
			mockMvc.perform(delete("/api/admin/role/role-9"))
					.andExpect(status().isOk());

			verify(service).delete("role-9");
		}
	}

	@Nested
	class ListRoles {

		private org.springframework.data.domain.Page<Role> pageOf(Role role) {
			return new org.springframework.data.domain.PageImpl<>(List.of(role));
		}

		@Test
		void returnsPagedRolesWithUserCounts() throws Exception {
			Role role = new Role();
			role.setId("role-1");
			RoleDto dto = roleDto();
			dto.setId("role-1");
			when(service.getPaged(any())).thenReturn(pageOf(role));
			when(mapper.mapFromDomainList(anyList())).thenReturn(new java.util.ArrayList<>(List.of(dto)));
			when(service.getUserCountsByRole()).thenReturn(java.util.Map.of("role-1", 3L));

			mockMvc.perform(get("/api/admin/role/paginated?draw=1&start=0&length=10"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.recordsTotal").value(1))
					.andExpect(jsonPath("$.data[0].name").value("Payments Clerk"))
					.andExpect(jsonPath("$.data[0].userCount").value(3));
		}

		@Test
		void usesSearchWhenProvided() throws Exception {
			when(service.search(org.mockito.ArgumentMatchers.eq("clerk"), any())).thenReturn(pageOf(new Role()));
			when(mapper.mapFromDomainList(anyList())).thenReturn(new java.util.ArrayList<>());
			when(service.getUserCountsByRole()).thenReturn(java.util.Map.of());

			mockMvc.perform(get("/api/admin/role/paginated?draw=1&start=0&length=10&search=clerk"))
					.andExpect(status().isOk());

			verify(service).search(org.mockito.ArgumentMatchers.eq("clerk"), any());
			verify(service, never()).getPaged(any());
		}

		@Test
		void defaultsUserCountToZeroForUnheldRoles() throws Exception {
			Role role = new Role();
			role.setId("role-1");
			RoleDto dto = roleDto();
			dto.setId("role-1");
			when(service.getPaged(any())).thenReturn(pageOf(role));
			when(mapper.mapFromDomainList(anyList())).thenReturn(new java.util.ArrayList<>(List.of(dto)));
			when(service.getUserCountsByRole()).thenReturn(java.util.Map.of());

			mockMvc.perform(get("/api/admin/role/paginated?draw=1&start=0&length=10"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.data[0].userCount").value(0));
		}
	}
}
