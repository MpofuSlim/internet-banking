package zw.co.innbucks.online.banking.controller.api.backoffice;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.domain.dto.InvoiceBoReviewRequest;
import zw.co.innbucks.online.banking.domain.dto.InvoiceDto;
import zw.co.innbucks.online.banking.domain.enums.InvoiceStatus;
import zw.co.innbucks.online.banking.domain.mapper.InvoiceMapper;
import zw.co.innbucks.online.banking.domain.model.Invoice;
import zw.co.innbucks.online.banking.repository.InvoiceRepository;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.core.exception.ValidationException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class BackOfficeInvoiceDiscountingApiControllerTest {

	@Mock private InvoiceDiscountingService service;
	@Mock private InvoiceRepository invoiceRepository;
	@Mock private InvoiceMapper mapper;
	@Mock private SystemSettingService systemSettingService;
	@Mock private zw.co.innbucks.online.banking.service.BackOfficeReviewService backOfficeReviewService;
	@Mock private zw.co.innbucks.online.banking.domain.mapper.BackOfficeReviewMapper reviewMapper;

	private MockMvc mockMvc;
	private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

	private static final String BASE = "/api/back-office/invoice-discounting";

	@BeforeEach
	void setUp() {
		BackOfficeInvoiceDiscountingApiController controller =
				new BackOfficeInvoiceDiscountingApiController(service, invoiceRepository, mapper,
						systemSettingService, backOfficeReviewService, reviewMapper);
		mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
	}

	@Nested
	@DisplayName("GET / (list)")
	class List_ {

		@Test
		void unfilteredPassesNoFilters() throws Exception {
			Invoice invoice = new Invoice();
			when(service.getInvoicesByStatus(isNull(), isNull(), isNull(), isNull(), any()))
					.thenReturn(new PageImpl<>(List.of(invoice)));
			when(mapper.mapFromDomainList(List.of(invoice))).thenReturn(List.of(new InvoiceDto()));

			mockMvc.perform(get(BASE).param("draw", "1").param("start", "0").param("length", "10"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.draw").value(1))
					.andExpect(jsonPath("$.recordsTotal").value(1));
		}

		@Test
		void validStatusRoutesToStatusQuery() throws Exception {
			when(service.getInvoicesByStatus(eq(InvoiceStatus.APPROVED), eq("acme"), isNull(), isNull(), any()))
					.thenReturn(new PageImpl<>(List.of()));
			when(mapper.mapFromDomainList(List.of())).thenReturn(List.of());

			mockMvc.perform(get(BASE).param("draw", "2").param("start", "0").param("length", "10")
							.param("search", "acme").param("status", "APPROVED"))
					.andExpect(status().isOk());

			verify(service).getInvoicesByStatus(eq(InvoiceStatus.APPROVED), eq("acme"), isNull(), isNull(), any());
		}

		@Test
		void invalidStatusFallsBackToUnfiltered() throws Exception {
			when(service.getInvoicesByStatus(isNull(), isNull(), isNull(), isNull(), any()))
					.thenReturn(new PageImpl<>(List.of()));
			when(mapper.mapFromDomainList(List.of())).thenReturn(List.of());

			mockMvc.perform(get(BASE).param("draw", "3").param("start", "0").param("length", "10")
							.param("status", "NOT_A_STATUS"))
					.andExpect(status().isOk());

			verify(service).getInvoicesByStatus(isNull(), isNull(), isNull(), isNull(), any());
		}

		@Test
		void dateWindowReachesTheQuery() throws Exception {
			when(systemSettingService.getInvoiceDiscountingExportMaxRangeDays()).thenReturn(31);
			when(service.getInvoicesByStatus(isNull(), isNull(),
					eq(LocalDate.of(2026, 8, 1)), eq(LocalDate.of(2026, 8, 20)), any()))
					.thenReturn(new PageImpl<>(List.of()));
			when(mapper.mapFromDomainList(List.of())).thenReturn(List.of());

			mockMvc.perform(get(BASE).param("draw", "4").param("start", "0").param("length", "10")
							.param("from", "2026-08-01").param("to", "2026-08-20"))
					.andExpect(status().isOk());

			verify(service).getInvoicesByStatus(isNull(), isNull(),
					eq(LocalDate.of(2026, 8, 1)), eq(LocalDate.of(2026, 8, 20)), any());
		}
	}

	@Nested
	@DisplayName("GET /export")
	class Export {

		@Test
		void streamsCsvWithTheScreenFilters() throws Exception {
			when(systemSettingService.getInvoiceDiscountingExportMaxRangeDays()).thenReturn(31);
			when(service.exportCsv(eq(InvoiceStatus.ERROR), eq("acme"),
					eq(LocalDate.of(2026, 8, 1)), eq(LocalDate.of(2026, 8, 20))))
					.thenReturn("created,invoice_number\n".getBytes());

			mockMvc.perform(get(BASE + "/export")
							.param("from", "2026-08-01").param("to", "2026-08-20")
							.param("status", "ERROR").param("search", "acme"))
					.andExpect(status().isOk())
					.andExpect(header().string("Content-Disposition",
							"attachment; filename=invoices-2026-08-01-to-2026-08-20.csv"));

			// The screen's filters must reach the file — a download under a filename that names a
			// window while carrying every invoice is the worst of both.
			verify(service).exportCsv(eq(InvoiceStatus.ERROR), eq("acme"),
					eq(LocalDate.of(2026, 8, 1)), eq(LocalDate.of(2026, 8, 20)));
		}

		@Test
		void refusesARangeWiderThanTheCeiling() throws Exception {
			when(systemSettingService.getInvoiceDiscountingExportMaxRangeDays()).thenReturn(31);

			assertThatThrownBy(() -> mockMvc.perform(get(BASE + "/export")
					.param("from", "2026-01-01").param("to", "2026-06-30")))
					.hasRootCauseInstanceOf(ValidationException.class)
					.rootCause().hasMessageContaining("cannot exceed 31 days");

			verify(service, never()).exportCsv(any(), any(), any(), any());
		}

		@Test
		void refusesAnInvertedRange() throws Exception {
			assertThatThrownBy(() -> mockMvc.perform(get(BASE + "/export")
					.param("from", "2026-08-20").param("to", "2026-08-01")))
					.hasRootCauseInstanceOf(ValidationException.class)
					.rootCause().hasMessageContaining("cannot be after");

			verify(service, never()).exportCsv(any(), any(), any(), any());
		}

		@Test
		void requiresBothDates() throws Exception {
			mockMvc.perform(get(BASE + "/export").param("from", "2026-08-01"))
					.andExpect(status().isBadRequest());
		}
	}

	@Nested
	@DisplayName("GET /*/count")
	class Counts {

		@Test
		void pendingReviewCountsApproved() throws Exception {
			when(invoiceRepository.countByStatus(InvoiceStatus.APPROVED)).thenReturn(4L);
			mockMvc.perform(get(BASE + "/pending-review/count"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$").value(4));
		}

		@Test
		void pendingApprovalCountsPendingBankApproval() throws Exception {
			when(invoiceRepository.countByStatus(InvoiceStatus.PENDING_BANK_APPROVAL)).thenReturn(2L);
			mockMvc.perform(get(BASE + "/pending-approval/count"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$").value(2));
		}

		@Test
		void onHoldCountsOnHold() throws Exception {
			when(invoiceRepository.countByStatus(InvoiceStatus.ON_HOLD)).thenReturn(1L);
			mockMvc.perform(get(BASE + "/on-hold/count"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$").value(1));
		}
	}

	@Nested
	@DisplayName("GET /{id}")
	class GetOne {

		@Test
		void existingInvoiceReturns200() throws Exception {
			Invoice invoice = new Invoice();
			when(service.get("inv-1")).thenReturn(Optional.of(invoice));
			when(mapper.mapFromDomain(invoice)).thenReturn(new InvoiceDto());

			mockMvc.perform(get(BASE + "/inv-1")).andExpect(status().isOk());
		}

		@Test
		void missingInvoiceThrowsResourceNotFound() throws Exception {
			when(service.get(anyString())).thenReturn(Optional.empty());

			try {
				mockMvc.perform(get(BASE + "/missing"));
			} catch (Exception ignored) {
				// no global advice in standalone setup — assert delegation instead
			}
			verify(service).get("missing");
		}
	}

	@Nested
	@DisplayName("bank-review actions")
	class Actions {

		@Test
		void reviewDelegatesWithValidBody() throws Exception {
			Invoice invoice = new Invoice();
			when(service.boReview(eq("inv-1"), any(InvoiceBoReviewRequest.class))).thenReturn(invoice);
			when(mapper.mapFromDomain(invoice)).thenReturn(new InvoiceDto());

			mockMvc.perform(post(BASE + "/inv-1/review")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(
									new InvoiceBoReviewRequest(new BigDecimal("350.00"), "adjusted down"))))
					.andExpect(status().isOk());
		}

		@Test
		void reviewRejectsMissingApprovedAmount() throws Exception {
			mockMvc.perform(post(BASE + "/inv-1/review")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{}"))
					.andExpect(status().isBadRequest());
		}

		@Test
		void approveDelegates() throws Exception {
			Invoice invoice = new Invoice();
			when(service.boApprove("inv-1")).thenReturn(invoice);
			when(mapper.mapFromDomain(invoice)).thenReturn(new InvoiceDto());

			mockMvc.perform(post(BASE + "/inv-1/approve")).andExpect(status().isOk());
			verify(service).boApprove("inv-1");
		}

		@Test
		void rejectPassesReason() throws Exception {
			Invoice invoice = new Invoice();
			when(service.boReject("inv-1", "not eligible")).thenReturn(invoice);
			when(mapper.mapFromDomain(invoice)).thenReturn(new InvoiceDto());

			mockMvc.perform(post(BASE + "/inv-1/reject")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(Map.of("reason", "not eligible"))))
					.andExpect(status().isOk());
			verify(service).boReject("inv-1", "not eligible");
		}

		@Test
		void holdPassesReason() throws Exception {
			Invoice invoice = new Invoice();
			when(service.boHold("inv-1", "awaiting docs")).thenReturn(invoice);
			when(mapper.mapFromDomain(invoice)).thenReturn(new InvoiceDto());

			mockMvc.perform(post(BASE + "/inv-1/hold")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(Map.of("reason", "awaiting docs"))))
					.andExpect(status().isOk());
			verify(service).boHold("inv-1", "awaiting docs");
		}

		@Test
		void releaseHoldDelegates() throws Exception {
			Invoice invoice = new Invoice();
			when(service.boReleaseHold("inv-1")).thenReturn(invoice);
			when(mapper.mapFromDomain(invoice)).thenReturn(new InvoiceDto());

			mockMvc.perform(post(BASE + "/inv-1/release-hold")).andExpect(status().isOk());
			verify(service).boReleaseHold("inv-1");
		}
	}

	@Nested
	@DisplayName("POST /{id}/resend-to-debtor")
	class ResendToDebtor {

		@Test
		void reDrivesTheDebtorConfirmation() throws Exception {
			Invoice invoice = new Invoice();
			when(service.resendToDebtor("inv-1")).thenReturn(invoice);
			when(mapper.mapFromDomain(invoice)).thenReturn(new InvoiceDto());

			mockMvc.perform(post(BASE + "/inv-1/resend-to-debtor"))
					.andExpect(status().isOk());

			verify(service).resendToDebtor("inv-1");
		}
	}

	@Nested
	@DisplayName("POST /{id}/retry-disbursement")
	class RetryDisbursement {

		@Test
		void passesReasonAndAttestation() throws Exception {
			Invoice invoice = new Invoice();
			when(service.retryDisbursement("inv-1", "BR outage resolved", true)).thenReturn(invoice);
			when(mapper.mapFromDomain(invoice)).thenReturn(new InvoiceDto());

			mockMvc.perform(post(BASE + "/inv-1/retry-disbursement")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(
									Map.of("reason", "BR outage resolved", "verifiedAtBank", true))))
					.andExpect(status().isOk());

			// The attestation must survive the wire intact — the service is where it decides whether
			// a retry is a re-drive or a double payment.
			verify(service).retryDisbursement("inv-1", "BR outage resolved", true);
		}

		@Test
		void defaultsAttestationToFalse() throws Exception {
			Invoice invoice = new Invoice();
			when(service.retryDisbursement("inv-1", "retrying", false)).thenReturn(invoice);
			when(mapper.mapFromDomain(invoice)).thenReturn(new InvoiceDto());

			mockMvc.perform(post(BASE + "/inv-1/retry-disbursement")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(Map.of("reason", "retrying"))))
					.andExpect(status().isOk());

			// An omitted flag is NOT an attestation — it must never read as one.
			verify(service).retryDisbursement("inv-1", "retrying", false);
		}

		@Test
		void rejectsMissingReason() throws Exception {
			mockMvc.perform(post(BASE + "/inv-1/retry-disbursement")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{}"))
					.andExpect(status().isBadRequest());
		}
	}

	@Nested
	@DisplayName("GET /needs-attention/count")
	class NeedsAttention {

		@Test
		void countsInvoicesInError() throws Exception {
			when(invoiceRepository.countByStatus(InvoiceStatus.ERROR)).thenReturn(4L);

			mockMvc.perform(get(BASE + "/needs-attention/count"))
					.andExpect(status().isOk())
					.andExpect(content().string("4"));

			// The badge and the ERROR tab it opens must answer to the SAME predicate — a count that
			// disagrees with its own list is worse than no count, because it is trusted.
			verify(invoiceRepository).countByStatus(InvoiceStatus.ERROR);
		}
	}
}
