package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import zw.co.innbucks.online.banking.util.StringListConverter;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every {@link StringListConverter} column MUST be declared {@code text}: the converter joins the
 * list into ONE string, so the column grows with the approver count / notification list, and the
 * varchar(255) default has overflowed in production (a cash instruction with 10 notification
 * emails failed its INSERT). ddl-auto only creates columns, never retypes them — the annotation
 * protects NEW environments; existing ones are widened by docs/db/widen-string-list-columns.sql.
 */
class StringListColumnDefinitionTest {

	@Test
	void everyStringListConverterColumnIsDeclaredText() throws Exception {

		var scanner = new ClassPathScanningCandidateComponentProvider(false);
		scanner.addIncludeFilter(new AnnotationTypeFilter(Entity.class));

		List<String> converterFields = new ArrayList<>();
		List<String> offenders = new ArrayList<>();

		for (var definition : scanner.findCandidateComponents("zw.co.innbucks.online.banking.domain.model")) {
			Class<?> entity = Class.forName(definition.getBeanClassName());
			for (Field field : entity.getDeclaredFields()) {
				Convert convert = field.getAnnotation(Convert.class);
				if (convert == null || convert.converter() != StringListConverter.class) {
					continue;
				}
				converterFields.add(entity.getSimpleName() + "." + field.getName());
				Column column = field.getAnnotation(Column.class);
				if (column == null || !"text".equals(column.columnDefinition())) {
					offenders.add(entity.getSimpleName() + "." + field.getName());
				}
			}
		}

		// The scan itself must have found the known fields, or a package move silently voids the test
		assertThat(converterFields).contains("ServiceRequest.notificationEmails", "Transaction.approvedBy");

		assertThat(offenders)
				.as("StringListConverter columns without @Column(columnDefinition = \"text\") — " +
						"the varchar(255) default overflows; see docs/db/widen-string-list-columns.sql")
				.isEmpty();
	}
}
