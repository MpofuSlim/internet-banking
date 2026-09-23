package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Invoice discounting's tables share the {@code idc_} prefix, and each keeps its columns' names in
 * {@code @Column(name = …)} while the Java names stay as the code knows them. That split has one trap:
 * an {@code @Index columnList} names COLUMNS, so a field given an explicit column name can no longer be
 * indexed by its field name — the index then names a column that does not exist and the app fails to
 * boot. This test catches it at build time instead.
 */
class IdcTableNamingTest {

	private static final List<Class<?>> IDC_ENTITIES =
			List.of(Invoice.class, DebtorSupplier.class, InvoiceDiscountingFacility.class);

	@Test
	void everyInvoiceDiscountingTableAndIndexCarriesThePrefix() {

		for (var entity : IDC_ENTITIES) {
			var table = entity.getAnnotation(Table.class);
			assertThat(table.name()).as(entity.getSimpleName() + " table").startsWith("idc_");
			for (Index index : table.indexes()) {
				assertThat(index.name()).as(entity.getSimpleName() + " index").startsWith("idc_");
			}
		}
	}

	@Test
	void everyIndexNamesARealColumn() {

		List<String> offenders = new ArrayList<>();
		for (var entity : IDC_ENTITIES) {
			var columns = columnNames(entity);
			for (Index index : entity.getAnnotation(Table.class).indexes()) {
				for (String column : index.columnList().split(",")) {
					if (!columns.contains(column.trim())) {
						offenders.add(entity.getSimpleName() + "." + index.name() + " -> " + column.trim());
					}
				}
			}
		}
		assertThat(offenders).as("@Index columnList entries that match no column").isEmpty();
	}

	/**
	 * What an index may call each field: the explicit column name when there is one, otherwise the field
	 * name (Hibernate resolves it through the naming strategy) or its snake_case physical name.
	 */
	private static Set<String> columnNames(Class<?> entity) {

		Set<String> names = new HashSet<>();
		for (Class<?> type = entity; type != null && type != Object.class; type = type.getSuperclass()) {
			for (Field field : type.getDeclaredFields()) {
				Column column = field.getAnnotation(Column.class);
				if (column != null && !column.name().isEmpty()) {
					names.add(column.name());
				} else {
					names.add(field.getName());
					names.add(field.getName().replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase());
				}
			}
		}
		return names;
	}
}
