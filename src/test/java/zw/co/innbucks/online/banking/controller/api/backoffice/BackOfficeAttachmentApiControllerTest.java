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
import zw.co.innbucks.online.banking.domain.dto.AttachmentDto;
import zw.co.innbucks.online.banking.domain.dto.AttachmentSessionRequest;
import zw.co.innbucks.online.banking.domain.dto.AttachmentSessionResponse;
import zw.co.innbucks.online.banking.domain.enums.AttachmentCategory;
import zw.co.innbucks.online.banking.domain.enums.OwnerType;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.enums.TelegraphicTransferDocumentType;
import zw.co.innbucks.online.banking.domain.enums.UploadedRole;
import zw.co.innbucks.online.banking.domain.model.Attachment;
import zw.co.innbucks.online.banking.service.AttachmentService;
import zw.co.innbucks.online.banking.service.attachment.AttachmentAccessLogger;
import zw.co.innbucks.online.banking.support.MockSecurityContext;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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

	// Back office is scoped by feature permission, not by participant. A back-office role that lacks
	// TELEGRAPHIC_TRANSFER_VIEW must not be able to pull a Telegraphic Transfer's supporting documents
	// through the generic attachment endpoint (which otherwise falls to the any-_VIEW backstop).
	@Nested
	class FeatureScopedAccess {

		@Test
		void downloadDeniedForNonTelegraphicRole() throws Exception {
			MockSecurityContext.setUserWithPermissions(SystemPermission.RTGS_VIEW);  // a BO role without TT_VIEW
			when(service.getForDownload(eq("att-tt-1"), any())).thenReturn(Attachment.builder()
					.category(AttachmentCategory.TELEGRAPHIC_TRANSFER_SUPPORTING)
					.originalFileName("invoice.pdf")
					.contentType("application/pdf")
					.sizeBytes(1234)
					.build());

			assertThatThrownBy(() -> mockMvc.perform(get("/api/back-office/attachments/att-tt-1/download")))
					.hasRootCauseInstanceOf(org.springframework.security.access.AccessDeniedException.class);

			// the document is never streamed or logged once access is refused
			verify(service, never()).openStream(any());
			verifyNoInteractions(accessLogger);
		}

		@Test
		void downloadAllowedForTelegraphicRole() throws Exception {
			MockSecurityContext.setUserWithPermissions(SystemPermission.TELEGRAPHIC_TRANSFER_VIEW);
			Attachment a = Attachment.builder()
					.category(AttachmentCategory.TELEGRAPHIC_TRANSFER_SUPPORTING)
					.originalFileName("invoice.pdf")
					.contentType("application/pdf")
					.sizeBytes(4)
					.build();
			when(service.getForDownload(eq("att-tt-1"), any())).thenReturn(a);
			when(service.openStream(a)).thenReturn(new ByteArrayInputStream("%PDF".getBytes(StandardCharsets.UTF_8)));

			mockMvc.perform(get("/api/back-office/attachments/att-tt-1/download"))
					.andExpect(status().isOk());

			verify(accessLogger).log(eq(a), any());
		}

		@Test
		void telegraphicDocumentLabelledInvoiceStaysWithTheTelegraphicPermission() throws Exception {
			// The client's document LABEL must never leak into the access decision. Access keys on the
			// category: an International Banking officer holds TELEGRAPHIC_TRANSFER_VIEW, not
			// INVOICE_DISCOUNTING_VIEW, and must still reach a document their client labelled "Invoice".
			MockSecurityContext.setUserWithPermissions(SystemPermission.TELEGRAPHIC_TRANSFER_VIEW);
			Attachment a = Attachment.builder()
					.category(AttachmentCategory.TELEGRAPHIC_TRANSFER_SUPPORTING)
					.documentType(TelegraphicTransferDocumentType.INVOICE)
					.originalFileName("invoice.pdf")
					.contentType("application/pdf")
					.sizeBytes(4)
					.build();
			when(service.getForDownload(eq("att-tt-inv"), any())).thenReturn(a);
			when(service.openStream(a)).thenReturn(new ByteArrayInputStream("%PDF".getBytes(StandardCharsets.UTF_8)));

			mockMvc.perform(get("/api/back-office/attachments/att-tt-inv/download"))
					.andExpect(status().isOk());
		}

		@Test
		void labellingADocumentInvoiceDoesNotOpenItToOtherRoles() throws Exception {
			// The mirror image: the label must not become a back door. A back-office role without
			// TELEGRAPHIC_TRANSFER_VIEW stays locked out of a TT document, whatever the client called it.
			MockSecurityContext.setUserWithPermissions(SystemPermission.RTGS_VIEW);
			when(service.getForDownload(eq("att-tt-inv"), any())).thenReturn(Attachment.builder()
					.category(AttachmentCategory.TELEGRAPHIC_TRANSFER_SUPPORTING)
					.documentType(TelegraphicTransferDocumentType.INVOICE)
					.originalFileName("invoice.pdf")
					.contentType("application/pdf")
					.sizeBytes(1234)
					.build());

			assertThatThrownBy(() -> mockMvc.perform(get("/api/back-office/attachments/att-tt-inv/download")))
					.hasRootCauseInstanceOf(org.springframework.security.access.AccessDeniedException.class);

			verify(service, never()).openStream(any());
			verifyNoInteractions(accessLogger);
		}

		@Test
		void listDeniedForNonTelegraphicRole() throws Exception {
			MockSecurityContext.setUserWithPermissions(SystemPermission.RTGS_VIEW);
			when(service.listFor(eq(OwnerType.TRANSACTION), eq("tx-tt-1"), any()))
					.thenReturn(List.of(AttachmentDto.builder()
							.category(AttachmentCategory.TELEGRAPHIC_TRANSFER_SUPPORTING)
							.build()));

			assertThatThrownBy(() -> mockMvc.perform(get("/api/back-office/attachments")
							.param("ownerType", "TRANSACTION")
							.param("ownerId", "tx-tt-1")))
					.hasRootCauseInstanceOf(org.springframework.security.access.AccessDeniedException.class);
		}

		@Test
		void listAllowedForUnscopedCategory() throws Exception {
			// KYC / POP / generic categories have no dedicated feature permission yet — they keep the
			// existing back-office-view default, so a non-TT role is not blocked from them.
			MockSecurityContext.setUserWithPermissions(SystemPermission.RTGS_VIEW);
			when(service.listFor(eq(OwnerType.TRANSACTION), eq("tx-kyc-1"), any()))
					.thenReturn(List.of(AttachmentDto.builder()
							.category(AttachmentCategory.KYC_DOC)
							.build()));

			mockMvc.perform(get("/api/back-office/attachments")
							.param("ownerType", "TRANSACTION")
							.param("ownerId", "tx-kyc-1"))
					.andExpect(status().isOk());
		}
	}
}
