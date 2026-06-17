package zw.co.innbucks.online.banking.config;

import org.junit.jupiter.api.Test;
import zw.co.innbucks.online.banking.config.EnumCheckConstraintReconciler.EnumColumn;
import zw.co.innbucks.online.banking.domain.model.Invoice;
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
	void discoversInvoiceStatusWithRenamedBankValues() {
		var columns = EnumCheckConstraintReconciler.enumColumnsOf(Invoice.class);

		// the reconciler must admit the renamed states (and must NOT carry the retired BO ones) —
		// this is what self-heals invoices_status_check after the BO->BANK rename
		assertThat(column(columns, "status")).get()
				.satisfies(c -> {
					assertThat(c.table()).isEqualTo("invoices");
					assertThat(c.values()).contains("PENDING_BANK_APPROVAL", "BANK_APPROVED", "DISBURSED");
					assertThat(c.values()).doesNotContain("PENDING_BO_APPROVAL", "BO_APPROVED");
				});
	}

	@Test
	void treatsPermissionsNameAsAStringEnumColumn() {
		var columns = EnumCheckConstraintReconciler.enumColumnsOf(Permission.class);

		assertThat(column(columns, "name")).get()
				.satisfies(c -> {
					assertThat(c.table()).isEqualTo("permissions");
					assertThat(c.values()).contains("INVOICE_DISCOUNTING_VIEW", "ROLE_ADMIN");
				});
	}

	@Test
	void ignoresEntitiesWithoutATable() {
		assertThat(EnumCheckConstraintReconciler.enumColumnsOf(String.class)).isEmpty();
	}
}
