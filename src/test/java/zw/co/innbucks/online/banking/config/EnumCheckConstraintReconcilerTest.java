package zw.co.innbucks.online.banking.config;

import org.junit.jupiter.api.Test;
import zw.co.innbucks.online.banking.config.EnumCheckConstraintReconciler.EnumColumn;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.domain.model.Transaction;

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
	void discoversStringEnumColumnsWithFieldNameColumns() {
		var columns = EnumCheckConstraintReconciler.enumColumnsOf(Transaction.class);

		assertThat(columns).allSatisfy(c -> assertThat(c.table()).isEqualTo("transactions"));
		// no @Column(name) on these — the column keeps the camelCase field name (identity naming)
		assertThat(column(columns, "extendedType")).get()
				.extracting(EnumColumn::values, org.assertj.core.api.InstanceOfAssertFactories.list(String.class))
				.contains("RTGS");
		assertThat(column(columns, "status")).isPresent();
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
}
