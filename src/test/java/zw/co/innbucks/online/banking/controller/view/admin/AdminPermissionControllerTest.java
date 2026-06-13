package zw.co.innbucks.online.banking.controller.view.admin;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.domain.dto.PermissionDto;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

class AdminPermissionControllerTest {

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new AdminPermissionController()).build();
	}

	@Test
	@SuppressWarnings("unchecked")
	void rendersFullCatalogueGroupedByArea() throws Exception {
		var result = mockMvc.perform(get("/admin/permissions"))
				.andExpect(status().isOk())
				.andExpect(view().name("admin/permissions"))
				.andExpect(model().attribute("permissionCount", SystemPermission.backOfficePermissions().size()))
				.andReturn();

		var groups = (Map<String, List<PermissionDto>>) result.getModelAndView()
				.getModel().get("permissionGroups");

		// every back office permission appears exactly once, under its declared domain
		long flattened = groups.values().stream().mapToLong(List::size).sum();
		assertThat(flattened).isEqualTo(SystemPermission.backOfficePermissions().size());
		assertThat(groups).containsKeys("Corporates", "Batch payments", "RTGS review", "Roles");
		groups.forEach((domain, perms) ->
				perms.forEach(p -> assertThat(p.getDomain()).isEqualTo(domain)));
	}
}
