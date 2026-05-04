package zw.co.innbucks.online.banking.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class StringListConverterTest {

	private final StringListConverter converter = new StringListConverter();

	@Nested
	@DisplayName("convertToDatabaseColumn()")
	class ToColumn {

		@Test
		void joinsWithSemicolon() {
			assertThat(converter.convertToDatabaseColumn(Arrays.asList("a", "b", "c")))
					.isEqualTo("a;b;c");
		}

		@Test
		void nullListReturnsEmptyString() {
			assertThat(converter.convertToDatabaseColumn(null)).isEmpty();
		}

		@Test
		void emptyListReturnsEmptyString() {
			assertThat(converter.convertToDatabaseColumn(Collections.emptyList())).isEmpty();
		}

		@Test
		void singleElementIsReturnedWithoutSeparator() {
			assertThat(converter.convertToDatabaseColumn(Collections.singletonList("only")))
					.isEqualTo("only");
		}
	}

	@Nested
	@DisplayName("convertToEntityAttribute()")
	class ToAttribute {

		@Test
		void splitsOnSemicolon() {
			List<String> result = converter.convertToEntityAttribute("a;b;c");
			assertThat(result).containsExactly("a", "b", "c");
		}

		@Test
		void nullReturnsEmptyList() {
			assertThat(converter.convertToEntityAttribute(null)).isEmpty();
		}

		@Test
		void emptyStringReturnsEmptyList() {
			assertThat(converter.convertToEntityAttribute("")).isEmpty();
		}

		@Test
		void blankStringReturnsEmptyList() {
			assertThat(converter.convertToEntityAttribute("   ")).isEmpty();
		}

		@Test
		void singleValueProducesSingletonList() {
			assertThat(converter.convertToEntityAttribute("only")).containsExactly("only");
		}
	}

	@Nested
	@DisplayName("round trip")
	class RoundTrip {

		@Test
		void listToStringAndBackPreservesOrder() {
			List<String> input = Arrays.asList("approver1", "approver2");
			String column = converter.convertToDatabaseColumn(input);
			assertThat(converter.convertToEntityAttribute(column)).containsExactlyElementsOf(input);
		}
	}
}
