package zw.co.innbucks.online.banking.config;

import org.junit.jupiter.api.Test;
import zw.co.innbucks.online.banking.config.EnumCheckConstraintReconciler.EnumColumn;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.domain.model.Transaction;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Covers the reflection that feeds the reconciler — the part most likely to drift. The DDL execution
 * itself is Postgres-specific and exercised by live boot.
 */
class EnumCheckConstraintReconcilerTest {

	private Optional<EnumColumn> column(List<EnumColumn> columns, String name) {
		return columns.stream().filter(c -> c.column().equals(name)).findFirst();
	}

	@Test
	void discoversStringEnumColumnsAsSnakeCasePhysicalNames() {
		var columns = EnumCheckConstraintReconciler.enumColumnsOf(Transaction.class);

		assertThat(columns).allSatisfy(c -> assertThat(c.table()).isEqualTo("transactions"));
		// no @Column(name) on these — the field name is snake_cased to the real physical column
		// (ddl-auto created extended_type, not "extendedType"), or the reconciler can't see the column.
		assertThat(column(columns, "extended_type")).get()
				.extracting(EnumColumn::values, org.assertj.core.api.InstanceOfAssertFactories.list(String.class))
				.contains("RTGS");
		assertThat(column(columns, "extendedType")).isEmpty();
		assertThat(column(columns, "status")).isPresent(); // single word — unchanged
	}

	@Test
	void toPhysicalColumnNameMatchesHibernateSnakeCasing() {
		assertThat(EnumCheckConstraintReconciler.toPhysicalColumnName("extendedType")).isEqualTo("extended_type");
		assertThat(EnumCheckConstraintReconciler.toPhysicalColumnName("notificationReviewReasonCode"))
				.isEqualTo("notification_review_reason_code");
		assertThat(EnumCheckConstraintReconciler.toPhysicalColumnName("status")).isEqualTo("status");
	}

	@Test
	void treatsPermissionsNameAsAStringEnumColumn() {
		var columns = EnumCheckConstraintReconciler.enumColumnsOf(Permission.class);

		// the rebuilt permissions_name_chk must admit every seeded permission — derived from the
		// SystemPermission enum, so a newly-added permission is covered without a hand-written ALTER
		assertThat(column(columns, "name")).get()
				.satisfies(c -> {
					assertThat(c.table()).isEqualTo("permissions");
					assertThat(c.values()).contains("ROLE_ADMIN", "CORPORATES_VIEW");
				});
	}

	@Test
	void ignoresEntitiesWithoutATable() {
		assertThat(EnumCheckConstraintReconciler.enumColumnsOf(String.class)).isEmpty();
	}

	@Test
	void mergeKeepsStoredValuesTheEnumNoLongerNames() {
		// enum was renamed BATCH_TRANSACTIONS -> BATCH_PAYMENT, but historical rows still hold the old
		// literal; the rebuilt CHECK must keep admitting it (widen-only), or their next UPDATE fails.
		var merged = EnumCheckConstraintReconciler.mergeAllowedValues(
				List.of("BATCH_PAYMENT", "STANDING_ORDER"),
				List.of("STANDING_ORDER", "BATCH_TRANSACTIONS"));

		// enum values first in declaration order, the legacy literal preserved, no duplicates
		assertThat(merged).containsExactly("BATCH_PAYMENT", "STANDING_ORDER", "BATCH_TRANSACTIONS");
	}

	@Test
	void mergeIsEnumOnlyWhenStoredValuesAreAllKnown() {
		var merged = EnumCheckConstraintReconciler.mergeAllowedValues(
				List.of("AUTH", "TRANSACTION"), List.of("AUTH"));

		assertThat(merged).containsExactly("AUTH", "TRANSACTION");
	}

	@Test
	void discoversConstraintsByExactColumnNotByDefinitionSubstring() throws Exception {
		// A CHECK is matched to its column by attribute name (pg_attribute.attname), which is exact.
		// The old pg_get_constraintdef(oid) ILIKE '%col%' let 'status' match notificationStatus's def
		// (and 'type' match extendedType's), so reconciling one column dropped a sibling's constraint.
		String source = Files.readString(Path.of(
				"src/main/java/zw/co/innbucks/online/banking/config/EnumCheckConstraintReconciler.java"));

		assertThat(source).contains("att.attname = ?");
		assertThat(source).doesNotContain("pg_get_constraintdef(oid) ILIKE");
		// drop + re-add must share one transaction so a failed add can't leave the column CHECK-less
		assertThat(source).contains("transactionTemplate.executeWithoutResult");
	}
}
