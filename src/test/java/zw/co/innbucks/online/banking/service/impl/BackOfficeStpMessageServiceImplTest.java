package zw.co.innbucks.online.banking.service.impl;

import feign.FeignException;
import feign.Request;
import feign.Response;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.core.dto.trustlink.SwiftMessageDetailDto;
import zw.co.innbucks.core.dto.trustlink.SwiftMessagePageDto;
import zw.co.innbucks.core.dto.trustlink.SwiftMessageSummaryDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.rest.client.TrustlinkClient;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BackOfficeStpMessageServiceImplTest {

	@Mock private TrustlinkClient trustlinkClient;
	@Mock private AuditEventPublisher auditEventPublisher;

	@InjectMocks private BackOfficeStpMessageServiceImpl service;

	@Nested
	@DisplayName("searchMessages()")
	class Search {

		@Test
		void passesEveryFilterThroughToTheUpstreamSearch() throws Exception {
			var from = LocalDate.of(2026, 8, 1);
			var to = LocalDate.of(2026, 8, 7);

			service.searchMessages(2, 25, from, to, "OUTBOUND", "SETTLED", "USD", "REF123", "0011", "MBCAZWHX");

			verify(trustlinkClient).searchSwiftMessages(2, 25, from, to, "OUTBOUND", "SETTLED", "USD",
					"REF123", "0011", "MBCAZWHX", null, null);
		}

		@Test
		void blankFiltersReachTheUpstreamAsAbsentRatherThanAnEmptyContains() throws Exception {
			service.searchMessages(0, 10, null, null, "  ", "", null, " ", "", "  ");

			verify(trustlinkClient).searchSwiftMessages(0, 10, null, null, null, null, null,
					null, null, null, null, null);
		}

		@Test
		void pageSizeIsClampedToTheUpstreamCap() throws Exception {
			// Asking past the cap only earns a 400 from trustlink — clamp instead of forwarding it.
			service.searchMessages(-1, 5000, null, null, null, null, null, null, null, null);

			verify(trustlinkClient).searchSwiftMessages(0, 200, null, null, null, null, null,
					null, null, null, null, null);
		}

		@Test
		void aZeroPageSizeStillAsksForOneRow() throws Exception {
			service.searchMessages(0, 0, null, null, null, null, null, null, null, null);

			verify(trustlinkClient).searchSwiftMessages(0, 1, null, null, null, null, null,
					null, null, null, null, null);
		}

		@Test
		void resultIsHandedBackUntouched() throws Exception {
			var page = SwiftMessagePageDto.builder().totalElements(7).page(0).size(10).build();
			when(trustlinkClient.searchSwiftMessages(anyInt(), anyInt(), isNull(), isNull(), isNull(), isNull(),
					isNull(), isNull(), isNull(), isNull(), isNull(), isNull())).thenReturn(page);

			assertThat(service.searchMessages(0, 10, null, null, null, null, null, null, null, null))
					.isSameAs(page);
		}

		@Test
		void upstreamFailureBecomesAReadableValidationError() {
			when(trustlinkClient.searchSwiftMessages(anyInt(), anyInt(), isNull(), isNull(), isNull(), isNull(),
					isNull(), isNull(), isNull(), isNull(), isNull(), isNull()))
					.thenThrow(new RuntimeException("connect timed out"));

			assertThatThrownBy(() -> service.searchMessages(0, 10, null, null, null, null, null, null, null, null))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("unavailable")
					// the Feign detail belongs in the log, never in front of the user
					.hasMessageNotContaining("connect timed out");
		}
	}

	@Nested
	@DisplayName("getMessage()")
	class Detail {

		@Test
		void passesTheUpstreamDetailThrough() throws Exception {
			var detail = SwiftMessageDetailDto.builder().id("message-1").rawMessage(":20:REF").build();
			when(trustlinkClient.getSwiftMessage("message-1")).thenReturn(detail);

			assertThat(service.getMessage("message-1")).isSameAs(detail);
		}

		@Test
		void blankIdIsRejectedBeforeAnyUpstreamCall() {
			assertThatThrownBy(() -> service.getMessage(" "))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("id");

			verifyNoInteractions(trustlinkClient);
		}

		@Test
		void upstreamFailureIsTranslated() {
			when(trustlinkClient.getSwiftMessage(any())).thenThrow(new RuntimeException("500 from trustlink"));

			assertThatThrownBy(() -> service.getMessage("message-1"))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("unavailable")
					.hasMessageNotContaining("500 from trustlink");
		}

		@Test
		void aMissingMessageSaysNotFoundNotUnavailable() {
			// A stale deep link (row soft-deleted since the ticket was written) is not an outage —
			// "try again later" would send ops retrying a page that can never load.
			var request = Request.create(Request.HttpMethod.GET, "/api/swift-messages/stale-id",
					Map.of(), null, StandardCharsets.UTF_8, null);
			when(trustlinkClient.getSwiftMessage("stale-id")).thenThrow(
					FeignException.errorStatus("trustlink", Response.builder()
							.status(404).reason("").request(request).build()));

			assertThatThrownBy(() -> service.getMessage("stale-id"))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("could not be found");
		}
	}

	@Nested
	@DisplayName("exportCsv()")
	class Export {

		private SwiftMessageSummaryDto message(int index) {
			return SwiftMessageSummaryDto.builder()
					.id("message-" + index)
					.created(LocalDateTime.of(2026, 8, 5, 10, 30))
					.direction("OUTBOUND")
					.messageType("103")
					.paymentReference("REF" + index)
					.systemReference("UETR-" + index)
					.amount(new BigDecimal("150.00"))
					.senderName("ACME LTD")
					.beneficiaryName("JOHN DOE")
					.status("SETTLED")
					.resubmitCount(1)
					.build();
		}

		private SwiftMessagePageDto page(int rows, long totalElements) {
			return SwiftMessagePageDto.builder()
					.totalElements(totalElements)
					.content(IntStream.range(0, rows).mapToObj(this::message).toList())
					.build();
		}

		@Test
		void writesAHeaderAndOneRowPerMessageAndRecordsTheExport() throws Exception {
			when(trustlinkClient.searchSwiftMessages(anyInt(), anyInt(), any(), any(), any(), any(),
					any(), any(), any(), any(), isNull(), isNull())).thenReturn(page(2, 2));

			var from = LocalDate.of(2026, 8, 1);
			var to = LocalDate.of(2026, 8, 7);
			String output = new String(service.exportCsv(from, to, "OUTBOUND", "SETTLED", null,
					"REF", "0011", null), StandardCharsets.UTF_8);

			assertThat(output).startsWith("date_received,direction,message_type,payment_reference,tracking_id_uetr");
			assertThat(output).contains("05 Aug 2026 10:30").contains("REF0").contains("REF1")
					.contains("UETR-0").contains("JOHN DOE").contains("SETTLED");

			// The export takes the SAME filters as the screen — a file that quietly ignored them
			// would claim a scope the operator never chose. Page size is pinned to the upstream cap.
			verify(trustlinkClient).searchSwiftMessages(eq(0), eq(200), eq(from), eq(to), eq("OUTBOUND"),
					eq("SETTLED"), isNull(), eq("REF"), eq("0011"), isNull(), isNull(), isNull());

			@SuppressWarnings("unchecked")
			ArgumentCaptor<Map<String, Object>> details = ArgumentCaptor.forClass(Map.class);
			verify(auditEventPublisher).publishSuccess(eq(AuditAction.STP_MESSAGES_EXPORTED),
					eq("SwiftMessage"), isNull(), details.capture());
			assertThat(details.getValue())
					.containsEntry("rows", 2)
					.containsEntry("direction", "OUTBOUND")
					.containsEntry("from", from)
					// EVERY filter that shaped the file must be reconstructable from the record —
					// an export narrowed by currency or counterparty BIC must not read as unfiltered.
					.containsKeys("currency", "bic");
		}

		@Test
		void pagesTheUpstreamUntilAShortPageSaysTheResultIsExhausted() throws Exception {
			when(trustlinkClient.searchSwiftMessages(eq(0), anyInt(), any(), any(), any(), any(),
					any(), any(), any(), any(), isNull(), isNull())).thenReturn(page(200, 205));
			when(trustlinkClient.searchSwiftMessages(eq(1), anyInt(), any(), any(), any(), any(),
					any(), any(), any(), any(), isNull(), isNull())).thenReturn(page(5, 205));

			String output = new String(service.exportCsv(null, null, null, null, null, null, null, null),
					StandardCharsets.UTF_8);

			// 205 data rows + 1 header
			assertThat(output.strip().lines()).hasSize(206);
			verify(trustlinkClient, times(2)).searchSwiftMessages(anyInt(), anyInt(), any(), any(),
					any(), any(), any(), any(), any(), any(), isNull(), isNull());
		}

		@Test
		void stopsAtTheRowCeilingAndSaysSoInTheFile() throws Exception {
			// The upstream always has another full page — only the ceiling can stop this export.
			when(trustlinkClient.searchSwiftMessages(anyInt(), anyInt(), any(), any(), any(), any(),
					any(), any(), any(), any(), isNull(), isNull())).thenReturn(page(200, 60_000));

			String output = new String(service.exportCsv(null, null, null, null, null, null, null, null),
					StandardCharsets.UTF_8);

			// NEVER a silent cut — the file itself must say it is not the whole story.
			assertThat(output).contains("# TRUNCATED: showing the 50000 most recent of 60000 matching messages");
			// header + 50 000 rows + the truncation line
			assertThat(output.strip().lines()).hasSize(50_002);
			verify(trustlinkClient, times(250)).searchSwiftMessages(anyInt(), anyInt(), any(), any(),
					any(), any(), any(), any(), any(), any(), isNull(), isNull());
		}

		@Test
		void neutralisesSpreadsheetFormulasInWireSuppliedNames() throws Exception {
			// Sender/beneficiary names come off the wire from other banks' systems — attacker-adjacent
			// free text, opened by definition on an ops workstation.
			var attack = message(0);
			attack.setBeneficiaryName("=HYPERLINK(\"http://evil.example\",\"Open\")");
			when(trustlinkClient.searchSwiftMessages(anyInt(), anyInt(), any(), any(), any(), any(),
					any(), any(), any(), any(), isNull(), isNull()))
					.thenReturn(SwiftMessagePageDto.builder().totalElements(1).content(List.of(attack)).build());

			String output = new String(service.exportCsv(null, null, null, null, null, null, null, null),
					StandardCharsets.UTF_8);

			assertThat(output).contains("'=HYPERLINK(");
			assertThat(output).doesNotContain(",\"=HYPERLINK(");
		}

		@Test
		void anEmptyResultStillExportsTheHeaderAndIsStillRecorded() throws Exception {
			when(trustlinkClient.searchSwiftMessages(anyInt(), anyInt(), any(), any(), any(), any(),
					any(), any(), any(), any(), isNull(), isNull())).thenReturn(page(0, 0));

			String output = new String(service.exportCsv(null, null, null, null, null, null, null, null),
					StandardCharsets.UTF_8);

			assertThat(output.strip().lines()).hasSize(1);
			verify(auditEventPublisher).publishSuccess(eq(AuditAction.STP_MESSAGES_EXPORTED),
					eq("SwiftMessage"), isNull(), any());
		}

		@Test
		void upstreamFailureIsTranslatedAndNoExportIsRecorded() {
			when(trustlinkClient.searchSwiftMessages(anyInt(), anyInt(), any(), any(), any(), any(),
					any(), any(), any(), any(), isNull(), isNull()))
					.thenThrow(new RuntimeException("connect timed out"));

			assertThatThrownBy(() -> service.exportCsv(null, null, null, null, null, null, null, null))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("unavailable");

			// No file left the building, so nothing may claim one did.
			verifyNoInteractions(auditEventPublisher);
		}
	}
}
