package zw.co.innbucks.online.banking.controller.api.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.BatchEntryValidationMode;
import zw.co.innbucks.online.banking.domain.enums.BatchType;
import zw.co.innbucks.online.banking.domain.enums.DebitMode;
import zw.co.innbucks.online.banking.domain.mapper.BatchMapper;
import zw.co.innbucks.online.banking.domain.mapper.TransactionMapper;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.BatchService;
import zw.co.innbucks.online.banking.service.FileExportService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ClientBatchApiControllerTest {

	@Mock private BatchService service;
	@Mock private BatchMapper batchMapper;
	@Mock private TransactionMapper transactionMapper;
	@Mock private FileExportService fileExportService;
	@Mock private AuthorizationService authorizationService;

	private MockMvc mockMvc;
	private final ObjectMapper objectMapper = new ObjectMapper();

	@BeforeEach
	void setUp() {
		ClientBatchApiController controller = new ClientBatchApiController(
				service, batchMapper, transactionMapper, fileExportService, authorizationService);
		mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
		MockSecurityContext.setDefaultUser();
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	@Nested
	@DisplayName("POST / (upload)")
	class Upload {

		@Test
		void forwardsFileAndParamsToService() throws Exception {
			MockMultipartFile file = new MockMultipartFile(
					"batchFile", "transfers.csv", "text/csv",
					"beneficiaryAccount,narration,amount\n2000,test,100\n".getBytes());

			when(service.processBatchUpload(any(), eq("REF"), eq("acc-1"), any(), any(),
					eq(BatchType.INTERNAL_TRANSFER), eq("None"), eq(DebitMode.INDIVIDUAL),
					eq(BatchEntryValidationMode.PRE_APPROVAL), eq("false"), any(), anyBoolean()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").resourceId("batch-1").build());

			mockMvc.perform(multipart("/api/client/batch/")
							.file(file)
							.param("batchReference", "REF")
							.param("batchType", "INTERNAL_TRANSFER")
							.param("batchImttWaiverReason", "None")
							.param("debitMode", "INDIVIDUAL")
							.param("batchSourceAccountId", "acc-1")
							.param("addBeneficiaryDetailsOnStatement", "false")
							.param("batchEntryValidationMode", "PRE_APPROVAL"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.responseCode").value("00"));
		}
	}

	@Nested
	@DisplayName("POST /approve")
	class Approve {

		@Test
		void forcesApprovalStatus() throws Exception {
			ActionApprovalRequest req = ActionApprovalRequest.builder()
					.actionId("12345678-1234-1234-1234-1234567890ab")
					.reference("REF1").token("123456")
					.status(ApprovalStatus.REJECTED)   // overridden to APPROVED by controller
					.build();

			when(service.processApproval(any())).thenReturn(
					ActionResponseDto.builder().responseCode("00").build());

			mockMvc.perform(post("/api/client/batch/approve")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(req)))
					.andExpect(status().isOk());

			verify(service).processApproval(org.mockito.ArgumentMatchers.argThat(
					r -> r.getStatus() == ApprovalStatus.APPROVED));
		}
	}

	@Nested
	@DisplayName("POST /reject")
	class Reject {

		@Test
		void rejectionPassesMessageToService() throws Exception {
			when(service.processApproval(any())).thenReturn(
					ActionResponseDto.builder().responseCode("02").build());

			String body = "{\"requestId\":\"batch-1\",\"message\":\"Invalid entries\"}";

			mockMvc.perform(post("/api/client/batch/reject")
							.contentType(MediaType.APPLICATION_JSON)
							.content(body))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.responseCode").value("02"));

			verify(service).processApproval(org.mockito.ArgumentMatchers.argThat(
					r -> r.getStatus() == ApprovalStatus.REJECTED
							&& "Invalid entries".equals(r.getMessage())
							&& "batch-1".equals(r.getResourceId())));
		}
	}
}
