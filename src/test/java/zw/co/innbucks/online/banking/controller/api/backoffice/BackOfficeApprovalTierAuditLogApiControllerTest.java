package zw.co.innbucks.online.banking.controller.api.backoffice;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.domain.model.ApprovalTierAuditLog;
import zw.co.innbucks.online.banking.repository.ApprovalTierAuditLogRepository;
import zw.co.innbucks.online.banking.service.impl.UserService;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class BackOfficeApprovalTierAuditLogApiControllerTest {

	@Mock private ApprovalTierAuditLogRepository repository;
	@Mock private UserService userService;

	private MockMvc mockMvc;

	private static final String CLIENT_ID = "corporate-1";
	private static final String URL = "/api/back-office/client/" + CLIENT_ID + "/approval-tiers/history/paginated";

	@BeforeEach
	void setUp() {
		BackOfficeApprovalTierAuditLogApiController controller =
				new BackOfficeApprovalTierAuditLogApiController(repository, userService);
		mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
	}

	@Nested
	@DisplayName("GET /history/paginated")
	class Paginated {

		@Test
		void returnsDataTableWithResolvedActorName() throws Exception {
			ApprovalTierAuditLog row = ApprovalTierAuditLog.builder()
					.participantId(CLIENT_ID).actorUserId(TestFixtures.USER_ID)
					.diffSummary("Initial configuration: Tier 1 'Ops'")
					.build();
			when(repository.findAllByParticipantIdOrderByCreatedDesc(eq(CLIENT_ID), any()))
					.thenReturn(new PageImpl<>(List.of(row)));
			when(userService.get(TestFixtures.USER_ID)).thenReturn(Optional.of(TestFixtures.user()));

			mockMvc.perform(get(URL).param("draw", "1").param("start", "0").param("length", "10"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.recordsTotal").value(1))
					.andExpect(jsonPath("$.data[0].diffSummary").value("Initial configuration: Tier 1 'Ops'"))
					.andExpect(jsonPath("$.data[0].actorName").isNotEmpty());
		}

		@Test
		void nullActorResolvesToSystem() throws Exception {
			ApprovalTierAuditLog row = ApprovalTierAuditLog.builder()
					.participantId(CLIENT_ID).actorUserId(null)
					.diffSummary("Approval mode: SEQUENTIAL -> PARALLEL")
					.build();
			when(repository.findAllByParticipantIdOrderByCreatedDesc(eq(CLIENT_ID), any()))
					.thenReturn(new PageImpl<>(List.of(row)));

			mockMvc.perform(get(URL).param("draw", "1").param("start", "0").param("length", "10"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.data[0].actorName").value("System"));
		}
	}
}
