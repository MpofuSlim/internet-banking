package zw.co.innbucks.online.banking.domain.mapper;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import zw.co.innbucks.online.banking.audit.AuditSanitizer;
import zw.co.innbucks.online.banking.domain.dto.BackOfficeChangeRequestDto;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Turns a captured change request into what a screen may see.
 *
 * <p>Hand-written rather than generated because the interesting part is not the field copy but the
 * MASKING: the payload is free-form JSON of whatever the maker submitted, so it can carry a password
 * or a token, and the queue is read by more people than may act on it. Reuses the audit trail's
 * sanitizer so a field masked in the audit record is masked on screen too — one rule, not two that
 * drift.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BackOfficeChangeRequestMapper {

	/** What a caller sees when the stored JSON cannot be read — never the raw string. */
	private static final String UNREADABLE = "{}";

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
	 * Masks credentials out of, and truncates identifiers in, one stored JSON document. Unreadable
	 * JSON yields an empty object: a payload we cannot parse is a payload we cannot prove is safe to
	 * show, and the checker still has the operation, target and maker to act on.
	 */
	String mask(String json) {

		if (json == null || json.isBlank()) {
			return json;
		}
		try {
			Map<String, Object> values = objectMapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {});
			return objectMapper.writeValueAsString(AuditSanitizer.sanitize(values));
		} catch (Exception e) {
			log.warn("Unreadable change-request payload could not be masked, returning an empty document", e);
			return UNREADABLE;
		}
	}
}
