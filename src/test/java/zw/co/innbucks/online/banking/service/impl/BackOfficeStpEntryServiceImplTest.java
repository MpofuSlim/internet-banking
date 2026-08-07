package zw.co.innbucks.online.banking.service.impl;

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

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BackOfficeStpEntryServiceImplTest {

	@Mock private TrustlinkClient trustlinkClient;

	@InjectMocks private BackOfficeStpEntryServiceImpl service;

	@Nested
	@DisplayName("searchEntries()")
	class Search {

		@Test
		void passesEveryFilterThroughToTheUpstreamSearch() throws Exception {
			var from = LocalDate.of(2026, 8, 1);
			var to = LocalDate.of(2026, 8, 7);

			service.searchEntries(2, 25, from, to, "OUTBOUND", "SETTLED", "USD", "REF123", "0011", "MBCAZWHX");

			verify(trustlinkClient).searchSwiftMessages(2, 25, from, to, "OUTBOUND", "SETTLED", "USD",
					"REF123", "0011", "MBCAZWHX", null, null);
		}

		@Test
		void blankFiltersReachTheUpstreamAsAbsentRatherThanAnEmptyContains() throws Exception {
			service.searchEntries(0, 10, null, null, "  ", "", null, " ", "", "  ");

			verify(trustlinkClient).searchSwiftMessages(0, 10, null, null, null, null, null,
					null, null, null, null, null);
		}

		@Test
		void pageSizeIsClampedToTheUpstreamCap() throws Exception {
			// Asking past the cap only earns a 400 from trustlink — clamp instead of forwarding it.
			service.searchEntries(-1, 5000, null, null, null, null, null, null, null, null);

			verify(trustlinkClient).searchSwiftMessages(0, 200, null, null, null, null, null,
					null, null, null, null, null);
		}

		@Test
		void aZeroPageSizeStillAsksForOneRow() throws Exception {
			service.searchEntries(0, 0, null, null, null, null, null, null, null, null);

			verify(trustlinkClient).searchSwiftMessages(0, 1, null, null, null, null, null,
					null, null, null, null, null);
		}

		@Test
		void resultIsHandedBackUntouched() throws Exception {
			var page = SwiftMessagePageDto.builder().totalElements(7).page(0).size(10).build();
			when(trustlinkClient.searchSwiftMessages(anyInt(), anyInt(), isNull(), isNull(), isNull(), isNull(),
					isNull(), isNull(), isNull(), isNull(), isNull(), isNull())).thenReturn(page);

			assertThat(service.searchEntries(0, 10, null, null, null, null, null, null, null, null))
					.isSameAs(page);
		}

		@Test
		void upstreamFailureBecomesAReadableValidationError() {
			when(trustlinkClient.searchSwiftMessages(anyInt(), anyInt(), isNull(), isNull(), isNull(), isNull(),
					isNull(), isNull(), isNull(), isNull(), isNull(), isNull()))
					.thenThrow(new RuntimeException("connect timed out"));

			assertThatThrownBy(() -> service.searchEntries(0, 10, null, null, null, null, null, null, null, null))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("unavailable")
					// the Feign detail belongs in the log, never in front of the user
					.hasMessageNotContaining("connect timed out");
		}
	}

	@Nested
	@DisplayName("getEntry()")
	class Detail {

		@Test
		void passesTheUpstreamDetailThrough() throws Exception {
			var detail = SwiftMessageDetailDto.builder().id("entry-1").rawMessage(":20:REF").build();
			when(trustlinkClient.getSwiftMessage("entry-1")).thenReturn(detail);

			assertThat(service.getEntry("entry-1")).isSameAs(detail);
		}

		@Test
		void blankIdIsRejectedBeforeAnyUpstreamCall() {
			assertThatThrownBy(() -> service.getEntry(" "))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("id");

			verifyNoInteractions(trustlinkClient);
		}

		@Test
		void upstreamFailureIsTranslated() {
			when(trustlinkClient.getSwiftMessage(any())).thenThrow(new RuntimeException("500 from trustlink"));

			assertThatThrownBy(() -> service.getEntry("entry-1"))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("unavailable")
					.hasMessageNotContaining("500 from trustlink");
		}
	}
}
