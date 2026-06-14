package zw.co.innbucks.online.banking.controller.api.client;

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
import zw.co.innbucks.online.banking.domain.dto.TierContextDto;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.ApprovalTierService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ClientApprovalTierApiControllerTest {

	@Mock private ActionService actionService;
	@Mock private ApprovalTierService approvalTierService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		ClientApprovalTierApiController controller =
				new ClientApprovalTierApiController(actionService, approvalTierService);
		mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
		MockSecurityContext.setDefaultUser();
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	@Nested
	@DisplayName("GET /action/{actionId}/context")
	class ByAction {

		// Tenant scoping pin: the lookup must be bound to the AUTHENTICATED participant —
		// client A can never read client B's action context by guessing ids.
		@Test
		void contextIsScopedToTheAuthenticatedParticipant() throws Exception {
			QueuedAction qa = TestFixtures.queuedAction(Action.TRANSACTION, AuthType.TIERED, "initiator");
			when(actionService.getAndValidateAction("action-1", TestFixtures.PARTICIPANT_ID)).thenReturn(qa);
			when(approvalTierService.getTierContext(eq(qa), eq(TestFixtures.USER_ID)))
					.thenReturn(TierContextDto.builder()
							.requiredLevel(2).requiredLevelName("Management")
							.requiredApprovals(2).approvedCount(1).build());

			mockMvc.perform(get("/api/client/approval-tiers/action/action-1/context"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.requiredLevel").value(2))
					.andExpect(jsonPath("$.requiredLevelName").value("Management"))
					.andExpect(jsonPath("$.approvedCount").value(1));

			verify(actionService).getAndValidateAction("action-1", TestFixtures.PARTICIPANT_ID);
		}
	}

	@Nested
	@DisplayName("GET /resource/{resourceId}/context")
	class ByResource {

		@Test
		void missingActionReturnsEmptyBodyNotAnError() throws Exception {
			when(actionService.getActionByResource("tx-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.empty());

			mockMvc.perform(get("/api/client/approval-tiers/resource/tx-1/context"))
					.andExpect(status().isOk())
					.andExpect(content().string(""));
		}

		@Test
		void foundActionReturnsItsTierContext() throws Exception {
			QueuedAction qa = TestFixtures.queuedAction(Action.TRANSACTION, AuthType.TIERED, "initiator");
			when(actionService.getActionByResource("tx-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(qa));
			when(approvalTierService.getTierContext(eq(qa), eq(TestFixtures.USER_ID)))
					.thenReturn(TierContextDto.builder().requiredLevel(1).requiredApprovals(1).build());

			mockMvc.perform(get("/api/client/approval-tiers/resource/tx-1/context"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.requiredLevel").value(1));
		}
	}
}
