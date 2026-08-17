package zw.co.innbucks.online.banking.service.impl;

import feign.FeignException;
import feign.Request;
import feign.Response;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.core.dto.trustlink.SwiftMessageDetailDto;
import zw.co.innbucks.core.dto.trustlink.SwiftMessagePageDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.rest.client.TrustlinkClient;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BackOfficeStpMessageServiceImplTest {

	@Mock private TrustlinkClient trustlinkClient;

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
}
