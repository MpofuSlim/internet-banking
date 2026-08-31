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
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.ApprovalTierDto;
import zw.co.innbucks.online.banking.domain.dto.ApprovalTierLimitDto;
import zw.co.innbucks.online.banking.domain.dto.SaveApprovalTiersRequest;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.mapper.ApprovalTierMapper;
import zw.co.innbucks.online.banking.domain.model.ApprovalTier;
import zw.co.innbucks.online.banking.service.ApprovalTierService;
import zw.co.innbucks.online.banking.service.BackOfficeChangeRequestService;
import zw.co.innbucks.online.banking.service.FileExportService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class BackOfficeApprovalTierApiControllerTest {

	@Mock private ApprovalTierService service;
	@Mock private ApprovalTierMapper mapper;
	@Mock private ParticipantService participantService;
	@Mock private FileExportService fileExportService;
	@Mock private BackOfficeChangeRequestService changeRequestService;

	private MockMvc mockMvc;
	private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

	private static final String CLIENT_ID = "corporate-1";
	private static final String BASE = "/api/back-office/client/" + CLIENT_ID + "/approval-tiers";

	@BeforeEach
	void setUp() {
		BackOfficeApprovalTierApiController controller = new BackOfficeApprovalTierApiController(
				service, mapper, participantService, fileExportService, changeRequestService);
		mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
	}

	private static SaveApprovalTiersRequest validSaveRequest() {
		return SaveApprovalTiersRequest.builder()
				.tiers(List.of(ApprovalTierDto.builder()
						.name("Operations").tierLevel(1).requiredApprovals(1)
						.memberIds(List.of("user-1"))
						.limits(List.of(ApprovalTierLimitDto.builder()
								.currency(Currency.USD)
								.maxAmount(BigDecimal.valueOf(1_000))
								.build()))
						.build()))
				.build();
	}

	@Nested
	@DisplayName("GET /approval-tiers")
	class GetTiers {

		@Test
		void returnsMappedTierList() throws Exception {
			List<ApprovalTier> tiers = List.of(ApprovalTier.builder().name("Ops").tierLevel(1).build());
			when(service.getTiers(CLIENT_ID)).thenReturn(tiers);
			when(mapper.mapFromDomainList(tiers))
					.thenReturn(List.of(ApprovalTierDto.builder().name("Ops").tierLevel(1).build()));

			mockMvc.perform(get(BASE))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$[0].name").value("Ops"))
					.andExpect(jsonPath("$[0].tierLevel").value(1));
		}
	}

	@Nested
	@DisplayName("PUT /approval-tiers")
	class SaveTiers {

		// The save is replace-all, so the client's live mandate must be untouched on the way out — it
		// changes only once a second officer approves the captured request.
		@Test
		void capturesTheSaveWithoutRewritingTheTiers() throws Exception {
			when(changeRequestService.submit(any(), any(), any(), any(), any()))
					.thenReturn(ActionResponseDto.builder().actionId("action-1").build());

			mockMvc.perform(put(BASE)
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(validSaveRequest())))
					.andExpect(status().isOk());

			// The tier configuration belongs to the client itself, so it is both the client and the
			// target of the request.
			verify(changeRequestService).submit(eq(BackOfficeOperation.CONFIGURE_APPROVAL_TIERS),
					eq(CLIENT_ID), eq(CLIENT_ID), eq("1 approval tiers"),
					any(SaveApprovalTiersRequest.class));
			verify(service, never()).saveTiers(anyString(), any());
		}

		@Test
		void emptyTierListIsA400() throws Exception {
			mockMvc.perform(put(BASE)
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"tiers\":[]}"))
					.andExpect(status().isBadRequest());

			verify(service, never()).saveTiers(anyString(), any());
			verifyNoInteractions(changeRequestService);
		}
	}

	@Nested
	@DisplayName("GET /report")
	class Report {

		@Test
		void downloadsPdfWithSafeFilename() throws Exception {
			when(fileExportService.generateApprovalTierProfile(CLIENT_ID))
					.thenReturn(new ByteArrayInputStream("pdf-bytes".getBytes()));
			when(participantService.findByIdAndValidate(CLIENT_ID))
					.thenReturn(TestFixtures.participant(AuthType.TIERED));

			mockMvc.perform(get(BASE + "/report"))
					.andExpect(status().isOk())
					.andExpect(header().string("Content-Disposition",
							containsString("ApprovalTiers-Acme_Corp-")));
		}
	}
}
