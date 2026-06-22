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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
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
 *   <li><b>Widen-only, never narrow</b> — the rebuilt constraint admits the union of the current
 *       enum values AND every value already stored in the column. An enum constant that is renamed
 *       or removed (e.g. {@code Action.BATCH_TRANSACTIONS} → {@code BATCH_PAYMENT}) leaves historical
 *       rows holding the old literal; deriving the CHECK from the enum alone would reject those rows
 *       on their next UPDATE (even a {@code version} backfill). Unioning with the stored values means
 *       a rebuilt CHECK can never reject a value already on disk.</li>
 *   <li><b>{@code NOT VALID}</b> — the rebuilt constraint enforces new inserts/updates but skips the
 *       validation scan of existing rows; with the widen-only union nothing on disk would fail it anyway.</li>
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
	private final PlatformTransactionManager transactionManager;

	/** Built from the injected transaction manager in {@link #run}; wraps each column's drop+add. */
	private TransactionTemplate transactionTemplate;

	@Override
	public void run(String... args) {

		if (!isPostgres()) {
			log.info("Enum CHECK reconciler: non-Postgres datasource — skipping");
			return;
		}

		transactionTemplate = new TransactionTemplate(transactionManager);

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

	/**
	 * Drops any CHECK on the column and re-adds {@code CHECK (col IN (<enum values ∪ stored values>)) NOT VALID}.
	 * The union is what makes this widen-only: a value already on disk (e.g. a renamed enum's old literal)
	 * is never dropped from the constraint, so it can never block a later UPDATE of that row.
	 */
	private boolean reconcile(EnumColumn col) {

		if (!tableExists(col.table())) {
			return false; // table not created yet (shouldn't happen post ddl-auto, but be safe)
		}

		// Boot-time DISTINCT scan of the column (not a hot path). Includes soft-deleted rows by design —
		// any row that exists must satisfy the CHECK on update, deleted or not.
		List<String> stored = jdbcTemplate.queryForList(
				String.format("SELECT DISTINCT \"%s\" FROM \"%s\" WHERE \"%s\" IS NOT NULL",
						col.column(), col.table(), col.column()),
				String.class);
		List<String> allowed = mergeAllowedValues(col.values(), stored);

		// Find CHECK constraints that actually constrain THIS column, matched by attribute number
		// (pg_constraint.conkey → pg_attribute.attname) — not by a substring of the constraint
		// definition. A def-substring ILIKE '%status%' wrongly matched notificationStatus's CHECK
		// (and '%type%' matched extendedType's), so reconciling one column dropped a sibling's
		// constraint; attname equality is exact and can never cross-match.
		List<String> existing = jdbcTemplate.queryForList(
				"SELECT con.conname FROM pg_constraint con " +
						"JOIN pg_attribute att ON att.attrelid = con.conrelid AND att.attnum = ANY (con.conkey) " +
						"WHERE con.conrelid = ?::regclass AND con.contype = 'c' AND att.attname = ?",
				String.class, col.table(), col.column());

		String inList = allowed.stream()
				.map(value -> "'" + value.replace("'", "''") + "'")
				.collect(Collectors.joining(", "));
		String constraintName = (col.table() + "_" + col.column() + "_chk").toLowerCase();

		// Drop + re-add in ONE transaction (Postgres DDL is transactional) so a failure to add the
		// rebuilt constraint rolls back the drop, instead of leaving the column with no CHECK at all.
		transactionTemplate.executeWithoutResult(status -> {
			for (String constraint : existing) {
				jdbcTemplate.execute(String.format("ALTER TABLE \"%s\" DROP CONSTRAINT \"%s\"",
						col.table(), constraint));
			}
			jdbcTemplate.execute(String.format(
					"ALTER TABLE \"%s\" ADD CONSTRAINT \"%s\" CHECK (\"%s\" IN (%s)) NOT VALID",
					col.table(), constraintName, col.column(), inList));
		});
		return true;
	}

	/**
	 * The values the rebuilt CHECK must admit: the current enum values (kept first, in declaration
	 * order, for a readable constraint) followed by any value already stored that the enum no longer
	 * names. Package-private + static so the widen-only invariant is unit-tested without a database.
	 */
	static List<String> mergeAllowedValues(List<String> enumValues, Collection<String> storedValues) {
		LinkedHashSet<String> merged = new LinkedHashSet<>(enumValues);
		merged.addAll(storedValues);
		return new ArrayList<>(merged);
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
	 * otherwise the field name converted to snake_case via {@link #toPhysicalColumnName} — this matches
	 * what ddl-auto created (Hibernate's default {@code CamelCaseToUnderscoresNamingStrategy}), so e.g.
	 * {@code extendedType} resolves to the real {@code extended_type} column rather than a non-existent
	 * {@code "extendedType"}.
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
				String columnName = column != null && !column.name().isEmpty()
						? column.name()
						: toPhysicalColumnName(field.getName());

				List<String> values = new ArrayList<>();
				for (Object constant : field.getType().getEnumConstants()) {
					values.add(((Enum<?>) constant).name());
				}
				columns.add(new EnumColumn(table.name(), columnName, values));
			}
		}
		return columns;
	}

	/**
	 * Mirrors Hibernate's default {@code CamelCaseToUnderscoresNamingStrategy}: insert an underscore at
	 * every lower/digit → upper boundary and lowercase the result, so {@code extendedType} →
	 * {@code extended_type} and {@code notificationReviewReasonCode} →
	 * {@code notification_review_reason_code}. Single-word fields ({@code status}) pass through unchanged.
	 */
	static String toPhysicalColumnName(String fieldName) {
		return fieldName.replaceAll("([a-z\\d])([A-Z])", "$1_$2").toLowerCase();
	}

	/** A string-enum column and the values its CHECK must admit. */
	record EnumColumn(String table, String column, List<String> values) {
	}
}
