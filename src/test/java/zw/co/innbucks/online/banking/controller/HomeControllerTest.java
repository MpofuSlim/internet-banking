package zw.co.innbucks.online.banking.controller;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.support.MockSecurityContext;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

class HomeControllerTest {

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new HomeController()).build();
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	@Nested
	@DisplayName("GET /")
	class Index {

		@Test
		void clientLandsOnClientHome() throws Exception {
			MockSecurityContext.setUserWithPermissions(SystemPermission.ROLE_CLIENT);

			mockMvc.perform(get("/"))
					.andExpect(status().isOk())
					.andExpect(view().name("client/index"))
					.andExpect(model().attribute("termsAccepted", true));
		}

		@Test
		void backOfficeUserLandsOnBackOfficeDashboard() throws Exception {
			MockSecurityContext.setUserWithPermissions(
					SystemPermission.ROLE_BACK_OFFICE,
					SystemPermission.ROLE_BACK_OFFICE_TELLER);

			mockMvc.perform(get("/"))
					.andExpect(status().isOk())
					.andExpect(view().name("backoffice/index"))
					.andExpect(model().attribute("termsAccepted", true));
		}

		@Test
		void adminLandsOnBackOfficeDashboard() throws Exception {
			MockSecurityContext.setUserWithPermissions(SystemPermission.ROLE_ADMIN);

			mockMvc.perform(get("/"))
					.andExpect(status().isOk())
					.andExpect(view().name("backoffice/index"));
		}

		@Test
		void systemSupportLandsOnBackOfficeDashboard() throws Exception {
			MockSecurityContext.setUserWithPermissions(SystemPermission.ROLE_BACK_OFFICE_SYSTEM_SUPPORT);

			mockMvc.perform(get("/"))
					.andExpect(status().isOk())
					.andExpect(view().name("backoffice/index"));
		}

		@Test
		void userWithClientAndBackOfficeRolesStaysOnClientHome() throws Exception {
			MockSecurityContext.setUserWithPermissions(
					SystemPermission.ROLE_CLIENT,
					SystemPermission.ROLE_BACK_OFFICE);

			mockMvc.perform(get("/"))
					.andExpect(status().isOk())
					.andExpect(view().name("client/index"));
		}
	}

	@Nested
	@DisplayName("GET /support")
	class Support {

		@Test
		void rendersSupportPage() throws Exception {
			mockMvc.perform(get("/support"))
					.andExpect(status().isOk())
					.andExpect(view().name("home/support"));
		}
	}
}
