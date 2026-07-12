package zw.co.innbucks.online.banking.audit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AuditSanitizerTest {

	@Test
	@DisplayName("account numbers keep only their last four digits")
	void partiallyMasksAccountNumbers() {

		var clean = AuditSanitizer.sanitize(Map.of(
				"sourceAccount", "2002256793030",
				"beneficiaryAccount", "1234567890"));

		assertThat(clean).containsEntry("sourceAccount", "****3030");
		assertThat(clean).containsEntry("beneficiaryAccount", "****7890");
	}

	@Test
	@DisplayName("credentials are dropped entirely, never partially")
	void fullyMasksCredentials() {

		var clean = AuditSanitizer.sanitize(Map.of(
				"password", "hunter2",
				"clearToken", "123456",
				"authCode", "654321"));

		assertThat(clean).containsEntry("password", "****");
		assertThat(clean).containsEntry("clearToken", "****");
		assertThat(clean).containsEntry("authCode", "****");
	}

	@Test
	@DisplayName("a masked field stays masked inside a before/after change")
	@SuppressWarnings("unchecked")
	void masksNestedChangeValues() {

		var clean = AuditSanitizer.sanitize(Map.of(
				"changes", Map.of("sourceAccount", Map.of("before", "2002256793030", "after", "2005888155805"))));

		var changes = (Map<String, Object>) clean.get("changes");
		var account = (Map<String, Object>) changes.get("sourceAccount");

		assertThat(account).containsEntry("before", "****3030");
		assertThat(account).containsEntry("after", "****5805");
	}

	@Test
	@DisplayName("a masked field stays masked inside a list")
	@SuppressWarnings("unchecked")
	void masksValuesInsideLists() {

		var clean = AuditSanitizer.sanitize(Map.of("accounts", List.of("2002256793030", "1234567890")));

		assertThat((List<Object>) clean.get("accounts")).containsExactly("****3030", "****7890");
	}

	@Test
	@DisplayName("business fields are left alone — the audit trail must stay readable")
	void leavesNonSensitiveFieldsUntouched() {

		var clean = AuditSanitizer.sanitize(Map.of("amount", "100.00", "currency", "USD", "status", "APPROVED"));

		assertThat(clean).containsEntry("amount", "100.00");
		assertThat(clean).containsEntry("currency", "USD");
		assertThat(clean).containsEntry("status", "APPROVED");
	}

	@Test
	@DisplayName("a value too short to partially mask is dropped entirely")
	void masksShortValuesCompletely() {

		var clean = AuditSanitizer.sanitize(Map.of("phone", "123"));

		assertThat(clean).containsEntry("phone", "****");
	}
}
