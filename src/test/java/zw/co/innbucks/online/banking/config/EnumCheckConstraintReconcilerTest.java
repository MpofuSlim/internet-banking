package zw.co.innbucks.online.banking.config;

import org.junit.jupiter.api.Test;
import zw.co.innbucks.online.banking.config.EnumCheckConstraintReconciler.EnumColumn;
import zw.co.innbucks.online.banking.domain.model.BackOfficeReview;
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
		// no @Column(name) on these — the column keeps the camelCase field name
		assertThat(column(columns, "extendedType")).get()
				.extracting(EnumColumn::values, org.assertj.core.api.InstanceOfAssertFactories.list(String.class))
				.contains("TELEGRAPHIC", "RTGS");
		assertThat(column(columns, "status")).isPresent();
	}

	@Test
	void resolvesExplicitColumnNames() {
		var columns = EnumCheckConstraintReconciler.enumColumnsOf(BackOfficeReview.class);

		// @Column(name = "resource_type") wins over the field name
		assertThat(column(columns, "resource_type")).isPresent();
		assertThat(column(columns, "status")).isPresent();
	}

	@Test
	void treatsPermissionsNameAsAStringEnumColumn() {
		var columns = EnumCheckConstraintReconciler.enumColumnsOf(Permission.class);

		assertThat(column(columns, "name")).get()
				.satisfies(c -> {
					assertThat(c.table()).isEqualTo("permissions");
					assertThat(c.values()).contains("TELEGRAPHIC_TRANSFER_VIEW", "INVOICE_DISCOUNTING_VIEW", "ROLE_ADMIN");
				});
	}

	@Test
	void ignoresEntitiesWithoutATable() {
		assertThat(EnumCheckConstraintReconciler.enumColumnsOf(String.class)).isEmpty();
	}
}
