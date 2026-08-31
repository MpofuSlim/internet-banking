package zw.co.innbucks.online.banking.domain.mapper;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import zw.co.innbucks.online.banking.domain.dto.BackOfficeChangeRequestDto;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Turns a captured change request into what a screen may see.
 *
 * <p>Hand-written rather than generated because the interesting part is not the field copy but the
 * MASKING: the payload is free-form JSON of whatever the maker submitted, so it can carry a
 * password, and the queue is read by more people than may act on it.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BackOfficeChangeRequestMapper {

	/** What a caller sees when the stored JSON cannot be read — never the raw string. */
	private static final String UNREADABLE = "{}";

	private static final String MASK = "****";

	/**
	 * Key fragments whose value is dropped entirely. Deliberately CREDENTIALS ONLY, and deliberately
	 * NOT the audit trail's sanitizer, which additionally truncates identifiers to their last four
	 * characters.
	 *
	 * <p>That rule is right for an audit record, which only has to be recognisable after the fact,
	 * and wrong here: this screen exists so a second officer can CHECK the values before they take
	 * effect, and an account number shown as four digits is one they cannot check. Its substring
	 * matching would also catch every sibling field — an account type would render as a mangled
	 * fragment of itself — degrading exactly the review this page is for. The values are ones the
	 * same staff already see in full on the screens where they are entered; a credential is not.
	 */
	private static final List<String> CREDENTIAL_KEYS =
			List.of("password", "pin", "token", "secret", "otp", "authcode", "apikey", "authorization");

	private final ObjectMapper objectMapper;

	public BackOfficeChangeRequestDto toDto(BackOfficeChangeRequest request, String makerName) {

		return BackOfficeChangeRequestDto.builder()
				.id(request.getId())
				.operation(String.valueOf(request.getOperation()))
				.status(String.valueOf(request.getStatus()))
				.clientId(request.getClientId())
				.clientName(request.getClientName())
				.targetId(request.getTargetId())
				.displayName(request.getDisplayName())
				.maker(request.getCreatedBy())
				.makerName(makerName)
				.payload(mask(request.getPayload()))
				.beforeSnapshot(mask(request.getBeforeSnapshot()))
				.rejectedReason(request.getRejectedReason())
				.createdResourceId(request.getCreatedResourceId())
				.failureMessage(request.getFailureMessage())
				.processed(request.getProcessed())
				.created(request.getCreated())
				.updated(request.getUpdated())
				.ownRequest(request.getCreatedBy() != null
						&& request.getCreatedBy().equalsIgnoreCase(WebUtil.getUserId()))
				.build();
	}

	/**
	 * Drops any credential out of one stored JSON document. Unreadable JSON yields an empty object: a
	 * payload we cannot parse is a payload we cannot prove is safe to show, and the checker still has
	 * the operation, target and maker to act on.
	 */
	String mask(String json) {

		if (json == null || json.isBlank()) {
			return json;
		}
		try {
			Map<String, Object> values =
					objectMapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {});
			var clean = new LinkedHashMap<String, Object>();
			values.forEach((key, value) -> clean.put(key, isCredential(key) ? MASK : value));
			return objectMapper.writeValueAsString(clean);
		} catch (Exception e) {
			log.warn("Unreadable change-request payload could not be masked, returning an empty document", e);
			return UNREADABLE;
		}
	}

	private static boolean isCredential(String key) {

		if (key == null || key.isBlank()) {
			return false;
		}
		var normalised = key.toLowerCase(Locale.ROOT);
		return CREDENTIAL_KEYS.stream().anyMatch(normalised::contains);
	}
}
