package zw.co.innbucks.online.banking.controller.api.backoffice;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.domain.dto.AttachmentSessionRequest;
import zw.co.innbucks.online.banking.domain.dto.AttachmentSessionResponse;
import zw.co.innbucks.online.banking.domain.enums.AttachmentCategory;
import zw.co.innbucks.online.banking.domain.enums.OwnerType;
import zw.co.innbucks.online.banking.domain.enums.UploadedRole;
import zw.co.innbucks.online.banking.service.AttachmentService;
import zw.co.innbucks.online.banking.service.attachment.AttachmentAccessLogger;
import zw.co.innbucks.online.banking.support.MockSecurityContext;

import java.time.LocalDateTime;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class BackOfficeAttachmentApiControllerTest {

	@Mock private AttachmentService       service;
	@Mock private AttachmentAccessLogger  accessLogger;

	private MockMvc mockMvc;
	private final ObjectMapper objectMapper = new ObjectMapper();

	@BeforeEach
	void setUp() {
		BackOfficeAttachmentApiController controller =
				new BackOfficeAttachmentApiController(service, accessLogger);
		mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
		MockSecurityContext.setDefaultUser();
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	@Nested
	class CreateSession {

		@Test
		void uploadedRoleIsBackOffice() throws Exception {

			AttachmentSessionRequest req = AttachmentSessionRequest.builder()
					.ownerType(OwnerType.TRANSACTION)
					.ownerId("tx-1")
					.category(AttachmentCategory.TELEGRAPHIC_TRANSFER_RESPONSE)
					.originalFileName("response.pdf")
					.declaredContentType("application/pdf")
					.totalSizeBytes(2_000_000L)
					.build();

			when(service.createSession(any(AttachmentSessionRequest.class), eq(UploadedRole.BACK_OFFICE)))
					.thenReturn(AttachmentSessionResponse.builder()
							.sessionId("sess-bo-1")
							.chunkSize(5 * 1024 * 1024)
							.totalChunks(1)
							.expiresAt(LocalDateTime.now().plusDays(1))
							.build());

			mockMvc.perform(post("/api/back-office/attachments/sessions")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(req)))
					.andExpect(status().isCreated())
					.andExpect(jsonPath("$.sessionId").value("sess-bo-1"));
		}
	}
}
