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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.domain.dto.AttachmentCompleteResponse;
import zw.co.innbucks.online.banking.domain.dto.AttachmentDto;
import zw.co.innbucks.online.banking.domain.dto.AttachmentSessionRequest;
import zw.co.innbucks.online.banking.domain.dto.AttachmentSessionResponse;
import zw.co.innbucks.online.banking.domain.dto.AttachmentSessionStatusDto;
import zw.co.innbucks.online.banking.domain.enums.AttachmentCategory;
import zw.co.innbucks.online.banking.domain.enums.OwnerType;
import zw.co.innbucks.online.banking.domain.enums.ScanStatus;
import zw.co.innbucks.online.banking.domain.enums.StorageKind;
import zw.co.innbucks.online.banking.domain.enums.UploadSessionStatus;
import zw.co.innbucks.online.banking.domain.enums.UploadedRole;
import zw.co.innbucks.online.banking.domain.model.Attachment;
import zw.co.innbucks.online.banking.service.AttachmentService;
import zw.co.innbucks.online.banking.service.attachment.AttachmentAccessLogger;
import zw.co.innbucks.online.banking.support.MockSecurityContext;

import java.io.ByteArrayInputStream;
import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ClientAttachmentApiControllerTest {

	@Mock private AttachmentService       service;
	@Mock private AttachmentAccessLogger  accessLogger;

	private MockMvc mockMvc;
	private final ObjectMapper objectMapper = new ObjectMapper();

	@BeforeEach
	void setUp() {
		ClientAttachmentApiController controller = new ClientAttachmentApiController(service, accessLogger);
		mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
		MockSecurityContext.setDefaultUser();
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	@Nested
	@DisplayName("POST /sessions")
	class CreateSession {

		@Test
		void validRequestReturns201() throws Exception {

			AttachmentSessionRequest req = AttachmentSessionRequest.builder()
					.ownerType(OwnerType.INVOICE)
					.ownerId("invoice-1")
					.category(AttachmentCategory.INVOICE)
					.originalFileName("doc.pdf")
					.declaredContentType("application/pdf")
					.totalSizeBytes(1_000_000L)
					.build();

			when(service.createSession(any(AttachmentSessionRequest.class), eq(UploadedRole.CLIENT)))
					.thenReturn(AttachmentSessionResponse.builder()
							.sessionId("sess-1")
							.chunkSize(5 * 1024 * 1024)
							.totalChunks(1)
							.expiresAt(LocalDateTime.now().plusDays(1))
							.build());

			mockMvc.perform(post("/api/client/attachments/sessions")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(req)))
					.andExpect(status().isCreated())
					.andExpect(jsonPath("$.sessionId").value("sess-1"))
					.andExpect(jsonPath("$.totalChunks").value(1));
		}

		@Test
		void missingRequiredFieldsReturn400() throws Exception {

			AttachmentSessionRequest empty = AttachmentSessionRequest.builder().build();

			mockMvc.perform(post("/api/client/attachments/sessions")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(empty)))
					.andExpect(status().isBadRequest());
		}
	}

	@Nested
	@DisplayName("GET /sessions/{id}")
	class GetSession {

		@Test
		void returnsStatusWithReceivedChunks() throws Exception {
			when(service.getSessionStatus("sess-1")).thenReturn(
					AttachmentSessionStatusDto.builder()
							.sessionId("sess-1")
							.totalChunks(3)
							.receivedChunks(List.of(0, 1))
							.expiresAt(LocalDateTime.now().plusHours(2))
							.status(UploadSessionStatus.OPEN)
							.build());

			mockMvc.perform(get("/api/client/attachments/sessions/sess-1"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.totalChunks").value(3))
					.andExpect(jsonPath("$.receivedChunks.length()").value(2));
		}
	}

	@Nested
	@DisplayName("PUT /sessions/{id}/chunks/{n}")
	class UploadChunk {

		@Test
		void octetStreamReturns204() throws Exception {

			byte[] payload = "%PDF-1.4 hello".getBytes();

			mockMvc.perform(put("/api/client/attachments/sessions/sess-1/chunks/0")
							.contentType(MediaType.APPLICATION_OCTET_STREAM)
							.content(payload))
					.andExpect(status().isNoContent());

			verify(service).writeChunk(eq("sess-1"), eq(0), any(), anyLong());
		}
	}

	@Nested
	@DisplayName("POST /sessions/{id}/complete")
	class CompleteSession {

		@Test
		void returnsAttachmentIdAndSha() throws Exception {

			when(service.completeSession("sess-1")).thenReturn(
					AttachmentCompleteResponse.builder()
							.attachmentId("att-1")
							.sha256("0".repeat(64))
							.build());

			mockMvc.perform(post("/api/client/attachments/sessions/sess-1/complete"))
					.andExpect(status().isCreated())
					.andExpect(jsonPath("$.attachmentId").value("att-1"))
					.andExpect(jsonPath("$.sha256").value("0".repeat(64)));
		}
	}

	@Nested
	@DisplayName("GET /attachments?ownerType&ownerId")
	class List_ {

		@Test
		void returnsListForOwner() throws Exception {

			when(service.listFor(eq(OwnerType.INVOICE), eq("invoice-1"), org.mockito.ArgumentMatchers.any())).thenReturn(List.of(
					AttachmentDto.builder()
							.id("att-1").ownerType(OwnerType.INVOICE).ownerId("invoice-1")
							.category(AttachmentCategory.INVOICE)
							.originalFileName("doc.pdf").contentType("application/pdf")
							.sizeBytes(1234).scanStatus(ScanStatus.CLEAN)
							.uploadedRole(UploadedRole.CLIENT).build()));

			mockMvc.perform(get("/api/client/attachments")
							.param("ownerType", "INVOICE")
							.param("ownerId", "invoice-1"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.length()").value(1))
					.andExpect(jsonPath("$[0].id").value("att-1"));
		}
	}

	@Nested
	@DisplayName("GET /{id}/download")
	class Download {

		@Test
		void streamsBytesWithContentDispositionAttachment() throws Exception {

			Attachment a = Attachment.builder()
					.participantId("p1").ownerType(OwnerType.INVOICE).ownerId("invoice-1")
					.category(AttachmentCategory.INVOICE)
					.sha256("0".repeat(64)).sizeBytes(13).contentType("application/pdf")
					.storageUri("file:///x").storageKind(StorageKind.FILESYSTEM)
					.scanStatus(ScanStatus.CLEAN).originalFileName("doc.pdf")
					.uploadedBy("u1").uploadedByName("Test").uploadedRole(UploadedRole.CLIENT)
					.build();
			a.setId("att-1");

			when(service.getForDownload(eq("att-1"), org.mockito.ArgumentMatchers.any())).thenReturn(a);
			when(service.openStream(a)).thenReturn(new ByteArrayInputStream("%PDF-1.4 body".getBytes()));

			mockMvc.perform(get("/api/client/attachments/att-1/download"))
					.andExpect(status().isOk())
					.andExpect(header().string("Content-Disposition",
							org.hamcrest.Matchers.startsWith("attachment;")))
					.andExpect(content().contentType("application/pdf"));

			verify(accessLogger).log(a, AttachmentAccessLogger.Kind.DOWNLOAD);
		}

		@Test
		void previewFlipsDispositionToInline() throws Exception {

			Attachment a = Attachment.builder()
					.participantId("p1").ownerType(OwnerType.INVOICE).ownerId("invoice-1")
					.category(AttachmentCategory.INVOICE)
					.sha256("0".repeat(64)).sizeBytes(5).contentType("application/pdf")
					.storageUri("file:///x").storageKind(StorageKind.FILESYSTEM)
					.scanStatus(ScanStatus.CLEAN).originalFileName("doc.pdf")
					.uploadedBy("u1").uploadedByName("Test").uploadedRole(UploadedRole.CLIENT)
					.build();
			a.setId("att-1");

			when(service.getForDownload(eq("att-1"), org.mockito.ArgumentMatchers.any())).thenReturn(a);
			when(service.openStream(a)).thenReturn(new ByteArrayInputStream("hello".getBytes()));

			mockMvc.perform(get("/api/client/attachments/att-1/download").param("preview", "true"))
					.andExpect(status().isOk())
					.andExpect(header().string("Content-Disposition",
							org.hamcrest.Matchers.startsWith("inline;")));

			verify(accessLogger).log(a, AttachmentAccessLogger.Kind.PREVIEW);
		}
	}

	@Nested
	@DisplayName("DELETE /{id} and /sessions/{id}")
	class DeleteOps {

		@Test
		void softDeleteReturns204() throws Exception {
			mockMvc.perform(delete("/api/client/attachments/att-1"))
					.andExpect(status().isNoContent());
			verify(service).softDelete("att-1", UploadedRole.CLIENT);
		}

		@Test
		void cancelSessionReturns204() throws Exception {
			mockMvc.perform(delete("/api/client/attachments/sessions/sess-1"))
					.andExpect(status().isNoContent());
			verify(service).cancelSession("sess-1");
		}
	}
}
