package zw.co.innbucks.online.banking.controller.api.admin;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminPermissionApiControllerTest {

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new AdminPermissionApiController()).build();
	}

	@Test
	void returnsTheFullBackOfficeCatalogWithDomains() throws Exception {
		int expectedSize = SystemPermission.backOfficePermissions().size();

		mockMvc.perform(get("/api/admin/permission/all"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(expectedSize)))
				.andExpect(jsonPath("$[?(@.name == 'BATCH_APPROVE')].domain").value("Batch payments"))
				.andExpect(jsonPath("$[?(@.name == 'ROLE_ADMIN')]").isEmpty())
				.andExpect(jsonPath("$[?(@.name == 'ROLE_BACK_OFFICE_TELLER')]").isEmpty());
	}
}
