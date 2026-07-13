package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.model.SystemSetting;
import zw.co.innbucks.online.banking.repository.SystemSettingRepository;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SystemSettingServiceImplTest {

	@Mock
	private SystemSettingRepository repository;

	@Mock
	private AuditEventPublisher auditEventPublisher;

	@InjectMocks
	private SystemSettingServiceImpl service;

	private SystemSetting setting(String key, String value, boolean enabled) {
		SystemSetting s = SystemSetting.builder()
				.key(key)
				.value(value)
				.enabled(enabled)
				.build();
		s.setId("setting-" + key);
		return s;
	}

	@Nested
	@DisplayName("getRtgsStpThresholds()")
	class Thresholds {

		@Test
		void returnsEmptyWhenMissing() {
			when(repository.findByKey("RTGS_STP_THRESHOLDS")).thenReturn(Optional.empty());
			assertThat(service.getRtgsStpThresholds()).isEmpty();
		}

		@Test
		void returnsEmptyWhenDisabled() {
			when(repository.findByKey("RTGS_STP_THRESHOLDS"))
					.thenReturn(Optional.of(setting("RTGS_STP_THRESHOLDS", "[{\"currency\":\"USD\",\"threshold\":1000}]", false)));
			assertThat(service.getRtgsStpThresholds()).isEmpty();
		}

		@Test
		void returnsParsedWhenEnabled() {
			when(repository.findByKey("RTGS_STP_THRESHOLDS"))
					.thenReturn(Optional.of(setting("RTGS_STP_THRESHOLDS",
							"[{\"currency\":\"USD\",\"threshold\":1000}]", true)));
			assertThat(service.getRtgsStpThresholds()).hasSize(1);
		}
	}

	@Nested
	@DisplayName("getAccountBranches()")
	class Branches {

		@Test
		void returnsEmptyWhenMissing() {
			when(repository.findByKey("BRANCH_CODES")).thenReturn(Optional.empty());
			assertThat(service.getAccountBranches()).isEmpty();
		}

		@Test
		void returnsEmptyWhenDisabled() {
			when(repository.findByKey("BRANCH_CODES"))
					.thenReturn(Optional.of(setting("BRANCH_CODES",
							"[{\"code\":\"BR01\",\"name\":\"Main\"}]", false)));
			assertThat(service.getAccountBranches()).isEmpty();
		}

		@Test
		void returnsBranchesWhenEnabled() {
			when(repository.findByKey("BRANCH_CODES"))
					.thenReturn(Optional.of(setting("BRANCH_CODES",
							"[{\"code\":\"BR01\",\"name\":\"Main\"}]", true)));
			assertThat(service.getAccountBranches()).hasSize(1);
		}
	}

	@Nested
	@DisplayName("validateAccountBranch()")
	class ValidateBranch {

		@Test
		void nullOrBlankPasses() {
			service.validateAccountBranch(null);
			service.validateAccountBranch("");
			verify(repository, never()).findByKey(any());
		}

		@Test
		void knownBranchPasses() {
			when(repository.findByKey("BRANCH_CODES"))
					.thenReturn(Optional.of(setting("BRANCH_CODES",
							"[{\"code\":\"BR01\",\"name\":\"Main\"}]", true)));
			service.validateAccountBranch("BR01");
		}

		@Test
		void unknownBranchThrows() {
			when(repository.findByKey("BRANCH_CODES"))
					.thenReturn(Optional.of(setting("BRANCH_CODES",
							"[{\"code\":\"BR01\",\"name\":\"Main\"}]", true)));
			assertThatThrownBy(() -> service.validateAccountBranch("NOPE"))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Unknown source branch");
		}
	}

	@Nested
	@DisplayName("update()")
	class Update {

		@Test
		void updatesExistingSetting() {
			SystemSetting existing = setting("KEY", "old", true);
			when(repository.findByKey("KEY")).thenReturn(Optional.of(existing));
			when(repository.save(existing)).thenReturn(existing);

			SystemSetting result = service.update("KEY", "new", false);

			assertThat(result.getValue()).isEqualTo("new");
			assertThat(result.isEnabled()).isFalse();
			verify(repository, times(1)).save(existing);
		}

		@Test
		@DisplayName("a settings change is recorded with what it WAS as well as what it now is")
		void recordsTheChangeWithItsBeforeAndAfter() {
			// These are the bank's runtime switches — ZIPIT_ENABLED, AUDIT_ENABLED, the RTGS thresholds.
			// "Someone changed a setting" is useless on its own; the before value is what makes the
			// record able to answer what actually changed.
			SystemSetting existing = setting("ZIPIT_ENABLED", "true", true);
			when(repository.findByKey("ZIPIT_ENABLED")).thenReturn(Optional.of(existing));
			when(repository.save(existing)).thenReturn(existing);

			service.update("ZIPIT_ENABLED", "false", false);

			var event = ArgumentCaptor.forClass(AuditEvent.class);
			verify(auditEventPublisher).publish(event.capture());

			assertThat(event.getValue().getAction()).isEqualTo(AuditAction.CONFIG_CHANGED);
			assertThat(event.getValue().getDetails())
					.containsEntry("key", "ZIPIT_ENABLED")
					.containsEntry("previousValue", "true")
					.containsEntry("newValue", "false")
					.containsEntry("previouslyEnabled", true)
					.containsEntry("enabled", false);
		}

		@Test
		void throwsWhenMissing() {
			when(repository.findByKey("MISSING")).thenReturn(Optional.empty());
			assertThatThrownBy(() -> service.update("MISSING", "val", true))
					.isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		void jsonValueWithInvalidJsonThrows() {
			SystemSetting existing = setting("JSON_KEY", "{}", true);
			existing.setJsonValue(true);
			when(repository.findByKey("JSON_KEY")).thenReturn(Optional.of(existing));

			assertThatThrownBy(() -> service.update("JSON_KEY", "{not-json", true))
					.isInstanceOf(IllegalArgumentException.class)
					.hasMessageContaining("Invalid JSON");
		}
	}

	@Nested
	@DisplayName("findByKey()")
	class FindByKey {

		@Test
		void delegatesToRepository() {
			SystemSetting s = setting("K", "v", true);
			when(repository.findByKey("K")).thenReturn(Optional.of(s));
			assertThat(service.findByKey("K")).contains(s);
		}
	}
}
