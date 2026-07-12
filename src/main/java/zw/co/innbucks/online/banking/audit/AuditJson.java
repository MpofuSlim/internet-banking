package zw.co.innbucks.online.banking.audit;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import lombok.extern.slf4j.Slf4j;

/**
 * JSON for the audit trail — compact, single-line.
 *
 * Not {@code Util.toJson}: the core mapper pretty-prints (INDENT_OUTPUT), which would bloat every
 * details column and, fatally, break the fallback file's one-JSON-object-per-line contract.
 */
@Slf4j
public final class AuditJson {

	private static final ObjectMapper MAPPER = new ObjectMapper()
			.registerModule(new JavaTimeModule())
			.disable(SerializationFeature.INDENT_OUTPUT)
			.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
			.disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
			.setSerializationInclusion(JsonInclude.Include.NON_NULL);

	private AuditJson() {

	}

	/** Null when there is nothing to record, or when serialisation fails — never throws. */
	public static String toJson(Object value) {

		if (value == null) {
			return null;
		}
		if (value instanceof java.util.Map<?, ?> map && map.isEmpty()) {
			return null;
		}

		try {
			return MAPPER.writeValueAsString(value);
		} catch (Exception e) {
			log.warn("Could not serialise audit details", e);
			return null;
		}
	}

	public static <T> T fromJson(String json, Class<T> type) throws java.io.IOException {

		return MAPPER.readValue(json, type);
	}
}
