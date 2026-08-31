package zw.co.innbucks.online.banking.service.impl.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;
import zw.co.innbucks.online.banking.service.BackOfficeChangeHandler;

/**
 * The JSON plumbing every handler shares. A stored payload that cannot be read must fail the
 * approval VISIBLY — the request lands FAILED with a message a person can act on — rather than
 * apply half a change or throw something unreadable at the checker.
 */
@Slf4j
@RequiredArgsConstructor
abstract class AbstractBackOfficeChangeHandler implements BackOfficeChangeHandler {

	protected final ObjectMapper objectMapper;

	protected <T> T payload(BackOfficeChangeRequest request, Class<T> type) {

		try {
			return objectMapper.readValue(request.getPayload(), type);
		} catch (Exception e) {
			log.error("Unreadable payload on change request {} ({})", request.getId(), request.getOperation(), e);
			throw new IllegalStateException("The captured details could not be read — capture the request again");
		}
	}

	protected String json(Object value) {

		try {
			return value == null ? null : objectMapper.writeValueAsString(value);
		} catch (Exception e) {
			log.error("Failed to serialise a change-request document of type {}", value.getClass(), e);
			throw new IllegalStateException("The details could not be processed");
		}
	}

	/** Reads the id the operation targets, refusing rather than acting on a request missing one. */
	protected String requireTargetId(BackOfficeChangeRequest request) {

		if (request.getTargetId() == null || request.getTargetId().isBlank()) {
			throw new IllegalStateException("The request does not name what it should change");
		}
		return request.getTargetId();
	}

	/** Reads the client the operation targets, refusing rather than acting on a request missing one. */
	protected String requireClientId(BackOfficeChangeRequest request) {

		if (request.getClientId() == null || request.getClientId().isBlank()) {
			throw new IllegalStateException("The request does not name the client it applies to");
		}
		return request.getClientId();
	}
}
