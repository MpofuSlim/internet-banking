package zw.co.innbucks.online.banking.config;

import jakarta.persistence.Column;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Keeps each Postgres CHECK constraint on an {@code @Enumerated(EnumType.STRING)} column in step
 * with its enum, on every boot.
 *
 * <p>This project runs Hibernate {@code ddl-auto=update}. Hibernate writes a {@code CHECK (col IN (...))}
 * when a column is first created and then NEVER updates it — so adding an enum value (a new
 * {@code ExtendedType}, {@code AuthType}, {@code BackOfficeReviewStatus}, or {@code SystemPermission})
 * used to require a hand-written, correctly-ordered ALTER before boot, and a missed or reverted one
 * broke startup ("violates check constraint &lt;table&gt;_&lt;col&gt;_check"). This runner removes that
 * whole class of failure: it derives the allowed values from the enums themselves (the single source of
 * truth) and rebuilds every such constraint each time the app starts.
 *
 * <p>Design choices:
 * <ul>
 *   <li><b>Discovered, not hand-listed</b> — walks the JPA metamodel, so a NEW enum column is covered
 *       automatically (no registry to forget to update).</li>
 *   <li><b>{@code NOT VALID}</b> — the rebuilt constraint enforces new inserts/updates but is not
 *       validated against existing rows, so a legacy row that predates a value (e.g. a retired
 *       permission) can never block boot.</li>
 *   <li><b>Runs first</b> ({@link Ordered#HIGHEST_PRECEDENCE}) — before {@code AppConfig}'s data
 *       seeding, so freshly-seeded permission rows pass the just-rebuilt constraint.</li>
 *   <li><b>Postgres only</b> — no-ops on other databases (H2 in tests), degrading gracefully.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
@Order(Ordered.HIGHEST_PRECEDENCE)
public class EnumCheckConstraintReconciler implements CommandLineRunner {

	private final EntityManagerFactory entityManagerFactory;
	private final JdbcTemplate jdbcTemplate;

	@Override
	public void run(String... args) {

		if (!isPostgres()) {
			log.info("Enum CHECK reconciler: non-Postgres datasource — skipping");
			return;
		}

		int reconciled = 0;
		for (EnumColumn column : discoverEnumColumns()) {
			try {
				if (reconcile(column)) {
					reconciled++;
				}
			} catch (Exception e) {
				// Never fail boot for one column — log and move on. If this was the permissions
				// column, seeding will surface the original error with full context downstream.
				log.warn("Enum CHECK reconcile skipped for {}.{}: {}", column.table(), column.column(), e.getMessage());
			}
		}
		log.info("Enum CHECK reconciler: rebuilt {} enum constraint(s) from their enums", reconciled);
	}

	/** Drops any CHECK on the column and re-adds {@code CHECK (col IN (<enum values>)) NOT VALID}. */
	private boolean reconcile(EnumColumn col) {

		if (!tableExists(col.table())) {
			return false; // table not created yet (shouldn't happen post ddl-auto, but be safe)
		}

		List<String> existing = jdbcTemplate.queryForList(
				"SELECT conname FROM pg_constraint WHERE conrelid = ?::regclass AND contype = 'c' " +
						"AND pg_get_constraintdef(oid) ILIKE ?",
				String.class, col.table(), "%" + col.column() + "%");

		for (String constraint : existing) {
			jdbcTemplate.execute(String.format("ALTER TABLE \"%s\" DROP CONSTRAINT \"%s\"",
					col.table(), constraint));
		}

		String inList = col.values().stream()
				.map(value -> "'" + value.replace("'", "''") + "'")
				.collect(Collectors.joining(", "));
		String constraintName = (col.table() + "_" + col.column() + "_chk").toLowerCase();

		jdbcTemplate.execute(String.format(
				"ALTER TABLE \"%s\" ADD CONSTRAINT \"%s\" CHECK (\"%s\" IN (%s)) NOT VALID",
				col.table(), constraintName, col.column(), inList));
		return true;
	}

	private boolean tableExists(String table) {
		Integer count = jdbcTemplate.queryForObject(
				"SELECT count(*) FROM information_schema.tables WHERE table_name = ?", Integer.class, table);
		return count != null && count > 0;
	}

	private boolean isPostgres() {
		try {
			String product = jdbcTemplate.execute(
					(ConnectionCallback<String>) c -> c.getMetaData().getDatabaseProductName());
			return product != null && product.toLowerCase().contains("postgresql");
		} catch (Exception e) {
			return false;
		}
	}

	private Set<EnumColumn> discoverEnumColumns() {
		Set<EnumColumn> columns = new LinkedHashSet<>();
		for (var entityType : entityManagerFactory.getMetamodel().getEntities()) {
			columns.addAll(enumColumnsOf(entityType.getJavaType()));
		}
		return columns;
	}

	/**
	 * Pure-reflection extraction of the STRING-enum columns of one entity. Package-private and static
	 * so it can be unit-tested without a database. Column name = {@code @Column(name)} when present,
	 * otherwise the field name verbatim (this codebase uses identity physical naming, so columns such
	 * as {@code extendedType} / {@code authType} keep their camelCase — hence the quoted identifiers).
	 */
	static List<EnumColumn> enumColumnsOf(Class<?> entityType) {

		Table table = entityType.getAnnotation(Table.class);
		if (table == null || table.name().isEmpty()) {
			return List.of();
		}

		List<EnumColumn> columns = new ArrayList<>();
		for (Class<?> type = entityType; type != null && type != Object.class; type = type.getSuperclass()) {
			for (Field field : type.getDeclaredFields()) {
				Enumerated enumerated = field.getAnnotation(Enumerated.class);
				if (enumerated == null || enumerated.value() != EnumType.STRING || !field.getType().isEnum()) {
					continue; // not a string-enum column (ORDINAL enums are integer columns, no CHECK)
				}
				Column column = field.getAnnotation(Column.class);
				String columnName = column != null && !column.name().isEmpty() ? column.name() : field.getName();

				List<String> values = new ArrayList<>();
				for (Object constant : field.getType().getEnumConstants()) {
					values.add(((Enum<?>) constant).name());
				}
				columns.add(new EnumColumn(table.name(), columnName, values));
			}
		}
		return columns;
	}

	/** A string-enum column and the values its CHECK must admit. */
	record EnumColumn(String table, String column, List<String> values) {
	}
}
