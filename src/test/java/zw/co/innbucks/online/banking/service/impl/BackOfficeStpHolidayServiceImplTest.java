package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.core.dto.trustlink.BusinessDayStatusDto;
import zw.co.innbucks.core.dto.trustlink.HolidayDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.rest.client.TrustlinkClient;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BackOfficeStpHolidayServiceImplTest {

	@Mock private TrustlinkClient     trustlinkClient;
	@Mock private AuditEventPublisher auditEventPublisher;

	@InjectMocks private BackOfficeStpHolidayServiceImpl service;

	private HolidayDto holiday(String id, LocalDate date, String name) {
		return HolidayDto.builder().id(id).date(date).name(name).build();
	}

	private AuditEvent capturePublishedEvent() {
		var captor = ArgumentCaptor.forClass(AuditEvent.class);
		verify(auditEventPublisher).publish(captor.capture());
		return captor.getValue();
	}

	@Nested
	@DisplayName("getManagedHolidays()")
	class ManagedWindow {

		@Test
		void queriesAYearBackAndTwoYearsForwardAndSortsMostRecentFirst() throws Exception {
			var today = LocalDate.now();
			when(trustlinkClient.getHolidays(today.minusYears(1), today.plusYears(2)))
					.thenReturn(List.of(
							holiday("1", today.minusMonths(2), "Old"),
							holiday("2", today.plusMonths(3), "Upcoming")));

			var holidays = service.getManagedHolidays();

			assertThat(holidays).extracting(HolidayDto::getName).containsExactly("Upcoming", "Old");
		}

		@Test
		void upstreamFailureBecomesAReadableValidationError() {
			when(trustlinkClient.getHolidays(any(), any())).thenThrow(new RuntimeException("connect timed out"));

			assertThatThrownBy(() -> service.getManagedHolidays())
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("unavailable")
					// the Feign detail belongs in the log, never in front of the user
					.hasMessageNotContaining("connect timed out");
		}
	}

	@Nested
	@DisplayName("createHoliday()")
	class Create {

		@Test
		void publishesAConfigChangeNamingTheDateAndHoliday() throws Exception {
			var date = LocalDate.of(2026, 8, 10);
			when(trustlinkClient.createHoliday(any())).thenReturn(holiday("holiday-1", date, "Heroes' Day"));

			service.createHoliday(HolidayDto.builder().date(date).name("Heroes' Day").build());

			var event = capturePublishedEvent();
			assertThat(event.getAction()).isEqualTo(AuditAction.CONFIG_CHANGED);
			assertThat(event.getResult()).isEqualTo(AuditResult.SUCCESS);
			assertThat(event.getResourceType()).isEqualTo("RtgsHoliday");
			assertThat(event.getResourceId()).isEqualTo("holiday-1");
			assertThat(event.getDetails())
					.containsEntry("change", "added")
					.containsEntry("date", "2026-08-10")
					.containsEntry("name", "Heroes' Day");
		}

		@Test
		void missingDateIsRejectedBeforeAnyUpstreamCall() {
			assertThatThrownBy(() -> service.createHoliday(HolidayDto.builder().name("Heroes' Day").build()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("date");

			verifyNoInteractions(trustlinkClient, auditEventPublisher);
		}

		@Test
		void blankNameIsRejectedBeforeAnyUpstreamCall() {
			assertThatThrownBy(() -> service.createHoliday(
					HolidayDto.builder().date(LocalDate.now()).name("  ").build()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("name");

			verifyNoInteractions(trustlinkClient, auditEventPublisher);
		}

		@Test
		void upstreamFailureIsTranslatedAndNothingIsAudited() {
			when(trustlinkClient.createHoliday(any())).thenThrow(new RuntimeException("500 from trustlink"));

			assertThatThrownBy(() -> service.createHoliday(
					HolidayDto.builder().date(LocalDate.now()).name("Heroes' Day").build()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("unavailable");

			// A change that did not happen must never leave a record saying it did.
			verify(auditEventPublisher, never()).publish(any());
		}
	}

	@Nested
	@DisplayName("deleteHoliday()")
	class Delete {

		@Test
		void recordsWhatWasRemovedByResolvingItBeforeTheDelete() throws Exception {
			var today = LocalDate.now();
			var date = today.plusDays(5);
			when(trustlinkClient.getHolidays(today.minusYears(1), today.plusYears(2)))
					.thenReturn(List.of(holiday("holiday-1", date, "Unity Day")));

			service.deleteHoliday("holiday-1");

			verify(trustlinkClient).deleteHoliday("holiday-1");
			var event = capturePublishedEvent();
			assertThat(event.getResourceId()).isEqualTo("holiday-1");
			assertThat(event.getDetails())
					.containsEntry("change", "removed")
					.containsEntry("date", date.toString())
					.containsEntry("name", "Unity Day");
		}

		@Test
		void stillDeletesAndAuditsWhenTheLookupFails() throws Exception {
			when(trustlinkClient.getHolidays(any(), any())).thenThrow(new RuntimeException("timeout"));

			service.deleteHoliday("holiday-1");

			verify(trustlinkClient).deleteHoliday("holiday-1");
			var event = capturePublishedEvent();
			assertThat(event.getResourceId()).isEqualTo("holiday-1");
			assertThat(event.getDetails()).containsEntry("change", "removed").doesNotContainKey("name");
		}

		@Test
		void blankIdIsRejectedBeforeAnyUpstreamCall() {
			assertThatThrownBy(() -> service.deleteHoliday(" "))
					.isInstanceOf(ValidationException.class);

			verifyNoInteractions(trustlinkClient, auditEventPublisher);
		}
	}

	@Nested
	@DisplayName("getBusinessDayStatus()")
	class Status {

		@Test
		void passesTheUpstreamVerdictThrough() throws Exception {
			var status = BusinessDayStatusDto.builder().businessDay(false).holidayName("Heroes' Day").build();
			when(trustlinkClient.getBusinessDayStatus()).thenReturn(status);

			assertThat(service.getBusinessDayStatus()).isSameAs(status);
		}

		@Test
		void upstreamFailureIsTranslated() {
			when(trustlinkClient.getBusinessDayStatus()).thenThrow(new RuntimeException("no route to host"));

			assertThatThrownBy(() -> service.getBusinessDayStatus())
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("unavailable");
		}
	}
}
