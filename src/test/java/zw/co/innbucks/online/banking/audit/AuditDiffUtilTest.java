package zw.co.innbucks.online.banking.audit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AuditDiffUtilTest {

	private Map<String, Object> map(Object... keyValues) {

		Map<String, Object> map = new HashMap<>();
		for (int i = 0; i < keyValues.length; i += 2) {
			map.put(String.valueOf(keyValues[i]), keyValues[i + 1]);
		}
		return map;
	}

	@Test
	@DisplayName("only changed fields appear, each as before/after")
	void reportsOnlyChangedFields() {

		var changes = AuditDiffUtil.diff(
				map("status", "PENDING", "amount", "100.00"),
				map("status", "AUTH_APPROVED", "amount", "100.00"));

		assertThat(changes).containsOnlyKeys("status");
		assertThat(changes.get("status")).isEqualTo(map("before", "PENDING", "after", "AUTH_APPROVED"));
	}

	@Test
	@DisplayName("identical states produce no changes")
	void identicalStatesProduceNoChanges() {

		assertThat(AuditDiffUtil.diff(map("status", "PENDING"), map("status", "PENDING"))).isEmpty();
	}

	@Test
	@DisplayName("a field added or cleared is a change, not a missing key")
	void addedAndClearedFieldsAreChanges() {

		var changes = AuditDiffUtil.diff(map("reason", "late"), map("approver", "john"));

		assertThat(changes).containsOnlyKeys("reason", "approver");
		assertThat(changes.get("reason")).isEqualTo(map("before", "late", "after", null));
		assertThat(changes.get("approver")).isEqualTo(map("before", null, "after", "john"));
	}

	@Test
	@DisplayName("write-noise and credential fields never reach the audit record")
	void ignoresNoiseAndCredentialFields() {

		var changes = AuditDiffUtil.diff(
				map("updated", "yesterday", "password", "old-hash", "token", "111111", "status", "PENDING"),
				map("updated", "today", "password", "new-hash", "token", "222222", "status", "PENDING"));

		assertThat(changes).isEmpty();
	}

	@Test
	@DisplayName("null states are tolerated — a creation diffs against nothing")
	void nullStatesAreTolerated() {

		assertThat(AuditDiffUtil.diff(null, null)).isEmpty();
		assertThat(AuditDiffUtil.diff(null, map("status", "INITIATED")))
				.containsEntry("status", map("before", null, "after", "INITIATED"));
	}

	@Test
	@DisplayName("plain objects are diffed by field")
	void diffsPlainObjects() {

		var changes = AuditDiffUtil.diff(new Snapshot("PENDING", "100.00"), new Snapshot("REJECTED", "100.00"));

		assertThat(changes).containsOnlyKeys("status");
	}

	/** Stands in for the DTO/snapshot a service hands the publisher — never a managed entity. */
	public record Snapshot(String status, String amount) {

	}
}
