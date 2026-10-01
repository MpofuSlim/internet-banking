package zw.co.innbucks.online.banking.controller.api.client;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.AttachmentDto;
import zw.co.innbucks.online.banking.domain.dto.InvoiceDto;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.mapper.InvoiceMapper;
import zw.co.innbucks.online.banking.domain.model.Attachment;
import zw.co.innbucks.online.banking.domain.model.Invoice;
import zw.co.innbucks.online.banking.service.AttachmentService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingService;
import zw.co.innbucks.online.banking.service.attachment.AttachmentAccessLogger;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.io.ByteArrayInputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ClientInvoiceConfirmationApiControllerTest {

	@Mock private InvoiceMapper             invoiceMapper;
	@Mock private InvoiceDiscountingService service;
	@Mock private AuthorizationService      authorizationService;
	@Mock private AttachmentService         attachmentService;
	@Mock private AttachmentAccessLogger    accessLogger;

	private MockMvc mockMvc;

	private static final String BASE = "/api/client/invoice-discounting/confirmations";

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new ClientInvoiceConfirmationApiController(
				invoiceMapper, service, authorizationService, attachmentService, accessLogger)).build();
		// the reads are for the people who confirm: a transaction approver (or CONFIRM_INVOICE holder)
		MockSecurityContext.setUserWithPermissions(zw.co.innbucks.online.banking.domain.enums.SystemPermission.ROLE_CLIENT,
				zw.co.innbucks.online.banking.domain.enums.SystemPermission.ROLE_CLIENT_CONFIRM_INVOICE);
	}

	/** A client user with neither permission has no business reading the anchor's queue. */
	@Test
	void aUserWhoCannotConfirmIsRefusedTheList() {
		MockSecurityContext.setDefaultUser();   // ROLE_CLIENT + INITIATE_TRANSACTION only

		org.assertj.core.api.Assertions.assertThatThrownBy(() ->
						mockMvc.perform(get(BASE + "/all").param("draw", "1").param("start", "0").param("length", "10")))
				.hasCauseInstanceOf(org.springframework.security.access.AccessDeniedException.class);
		org.mockito.Mockito.verify(service, org.mockito.Mockito.never())
				.getDebtorInvoices(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any(),
						org.mockito.ArgumentMatchers.any());
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	/** The list is the signed-in DEBTOR's, and every row goes through the debtor mapper (no pricing). */
	@Test
	void listIsDebtorScopedAndUsesTheDebtorMapper() throws Exception {
		when(service.getDebtorInvoices(eq(TestFixtures.PARTICIPANT_ID), isNull(), any()))
				.thenReturn(new PageImpl<>(List.of()));
		when(invoiceMapper.mapForDebtorList(List.of())).thenReturn(List.of());

		mockMvc.perform(get(BASE + "/all").param("draw", "1").param("start", "0").param("length", "10"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.draw").value(1));

		verify(invoiceMapper).mapForDebtorList(List.of());
		verify(invoiceMapper, never()).mapFromDomainList(any());
	}

	@Test
	void initiateOpensTheDebtorsConfirmation() throws Exception {
		when(service.initiateDebtorConfirmation("inv-1"))
				.thenReturn(ActionResponseDto.builder().responseCode("00").actionId("a-1").build());

		mockMvc.perform(post(BASE + "/initiate/approval")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"requestId\":\"inv-1\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.actionId").value("a-1"));
	}

	@Test
	void approveStampsTheApprovedStatusBeforeTheService() throws Exception {
		when(service.processDebtorConfirmation(any())).thenReturn(new Invoice());
		when(invoiceMapper.mapForDebtor(any())).thenReturn(new InvoiceDto());

		mockMvc.perform(post(BASE + "/approve")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"resourceId\":\"inv-1\",\"actionId\":\"12345678-1234-1234-1234-123412345678\",\"token\":\"123456\",\"reference\":\"REF001\"}"))
				.andExpect(status().isOk());

		var request = ArgumentCaptor.forClass(ActionApprovalRequest.class);
		verify(service).processDebtorConfirmation(request.capture());
		assertThat(request.getValue().getStatus()).isEqualTo(ApprovalStatus.APPROVED);
	}

	@Test
	void declineCarriesTheReasonAsARejection() throws Exception {
		when(service.processDebtorConfirmation(any())).thenReturn(new Invoice());
		when(invoiceMapper.mapForDebtor(any())).thenReturn(new InvoiceDto());

		mockMvc.perform(post(BASE + "/reject")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"requestId\":\"inv-1\",\"message\":\"Goods not received\"}"))
				.andExpect(status().isOk());

		var request = ArgumentCaptor.forClass(ActionApprovalRequest.class);
		verify(service).processDebtorConfirmation(request.capture());
		assertThat(request.getValue().getStatus()).isEqualTo(ApprovalStatus.REJECTED);
		assertThat(request.getValue().getResourceId()).isEqualTo("inv-1");
		assertThat(request.getValue().getMessage()).isEqualTo("Goods not received");
	}

	@Test
	void documentsComeThroughTheDebtorScopedRead() throws Exception {
		when(service.getDebtorInvoiceDocuments("inv-1"))
				.thenReturn(List.of(AttachmentDto.builder().id("att-1").originalFileName("invoice.pdf").build()));

		mockMvc.perform(get(BASE + "/inv-1/documents"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].id").value("att-1"));
	}

	@Test
	void downloadStreamsTheScopedAttachmentAndLogsTheAccess() throws Exception {
		var attachment = new Attachment();
		attachment.setOriginalFileName("invoice.pdf");
		attachment.setContentType("application/pdf");
		attachment.setSizeBytes(3);
		when(service.getDebtorInvoiceDocument("inv-1", "att-1")).thenReturn(attachment);
		when(attachmentService.openStream(attachment)).thenReturn(new ByteArrayInputStream("pdf".getBytes()));

		mockMvc.perform(get(BASE + "/inv-1/documents/att-1/download").param("preview", "true"))
				.andExpect(status().isOk())
				.andExpect(header().string("Content-Disposition", "inline; filename*=UTF-8''invoice.pdf"));

		verify(accessLogger).log(attachment, AttachmentAccessLogger.Kind.PREVIEW);
	}
}
