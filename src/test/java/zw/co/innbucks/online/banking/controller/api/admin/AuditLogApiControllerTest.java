package zw.co.innbucks.online.banking.controller.api.admin;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.dto.AuditSearchCriteria;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.model.AuditLog;
import zw.co.innbucks.online.banking.service.AuditService;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class AuditLogApiControllerTest {

	@Mock
	private AuditService auditService;

	@Mock
	private AuditEventPublisher auditEventPublisher;

	@InjectMocks
	private AuditLogApiController controller;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {

		mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
	}

	private AuditLog auditLog() {

		return AuditLog.builder()
				.id("audit-1")
				.action(AuditAction.LOGIN_SUCCESS)
				.category(AuditAction.LOGIN_SUCCESS.getCategory())
				.result(AuditResult.SUCCESS)
				.username("john.doe")
				.created(LocalDateTime.now())
				.build();
	}

	private AuditEvent published() {

		var captor = ArgumentCaptor.forClass(AuditEvent.class);
		verify(auditEventPublisher).publish(captor.capture());
		return captor.getValue();
	}

	@Test
	@DisplayName("searching the audit trail is itself audited — the watchers are watched")
	void searchIsAudited() throws Exception {

		when(auditService.search(any(AuditSearchCriteria.class), any(Pageable.class)))
				.thenReturn(new PageImpl<>(List.of(auditLog())));

		mockMvc.perform(get("/api/admin/audit/paginated")
						.param("draw", "1").param("start", "0").param("length", "50")
						.param("category", "AUTHENTICATION"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data[0].username").value("john.doe"));

		var event = published();
		assertThat(event.getAction()).isEqualTo(AuditAction.AUDIT_LOG_SEARCHED);
		assertThat(event.getDetails()).containsEntry("matches", 1L);
	}

	@Test
	@DisplayName("paging through results does not record a fresh search per page — that would bury the real activity")
	void pagingIsNotRecordedAsANewSearch() throws Exception {

		when(auditService.search(any(AuditSearchCriteria.class), any(Pageable.class)))
				.thenReturn(new PageImpl<>(List.of(auditLog())));

		mockMvc.perform(get("/api/admin/audit/paginated")
						.param("draw", "2").param("start", "50").param("length", "50"))
				.andExpect(status().isOk());

		verify(auditEventPublisher, never()).publish(any(AuditEvent.class));
	}

	@Test
	@DisplayName("opening a single record records who opened which one")
	void viewingARecordIsAudited() throws Exception {

		when(auditService.get("audit-1")).thenReturn(Optional.of(auditLog()));

		mockMvc.perform(get("/api/admin/audit/audit-1"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value("audit-1"));

		var event = published();
		assertThat(event.getAction()).isEqualTo(AuditAction.AUDIT_LOG_VIEWED);
		assertThat(event.getResourceId()).isEqualTo("audit-1");
	}

	@Test
	@DisplayName("an export is recorded — a copy of who did what now exists outside the system")
	void exportIsAudited() throws Exception {

		when(auditService.exportCsv(any(AuditSearchCriteria.class)))
				.thenReturn("When,Action\n".getBytes());

		mockMvc.perform(get("/api/admin/audit/export").param("category", "TRANSACTION"))
				.andExpect(status().isOk())
				.andExpect(header().string("Content-Disposition",
						org.hamcrest.Matchers.containsString("audit-trail-")))
				.andExpect(content().contentTypeCompatibleWith("text/csv"));

		assertThat(published().getAction()).isEqualTo(AuditAction.AUDIT_LOG_EXPORTED);
	}

	@Test
	@DisplayName("a malformed date is a 400, not a 500")
	void malformedDateIsRejected() throws Exception {

		mockMvc.perform(get("/api/admin/audit/paginated")
						.param("draw", "1").param("start", "0").param("length", "50")
						.param("fromDate", "yesterday"))
				.andExpect(status().isBadRequest());
	}

	@Test
	@DisplayName("an unknown record id is a 404")
	void unknownRecordIsNotFound() throws Exception {

		when(auditService.get("nope")).thenReturn(Optional.empty());

		mockMvc.perform(get("/api/admin/audit/nope"))
				.andExpect(status().isNotFound());
	}
}
