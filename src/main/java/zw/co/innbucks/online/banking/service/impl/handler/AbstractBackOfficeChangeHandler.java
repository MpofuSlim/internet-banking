package zw.co.innbucks.online.banking.service.impl.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;
import zw.co.innbucks.online.banking.service.BackOfficeChangeHandler;

/**
 * The JSON plumbing every handler shares. A stored payload that cannot be read must fail VISIBLY —
 * the request lands failed with a message a person can act on — rather than apply half a change or
 * throw something unreadable at the checker.
 *
 * <p>Every refusal here is a {@link ValidationException} and never a runtime one, for two reasons
 * that both bite: these methods run at CAPTURE time as well as at approval, where an unhandled
 * runtime exception surfaces to the maker as a bare 500; and the approval path only preserves a
 * {@code ValidationException}'s message, replacing anything else with a generic failure — so a
 * runtime throw would hide the very explanation it was written to give.
 */
@Slf4j
@RequiredArgsConstructor
abstract class AbstractBackOfficeChangeHandler implements BackOfficeChangeHandler {

	protected final ObjectMapper objectMapper;

	@SneakyThrows
	protected <T> T payload(BackOfficeChangeRequest request, Class<T> type) {

		try {
			return objectMapper.readValue(request.getPayload(), type);
		} catch (Exception e) {
			log.error("Unreadable payload on change request {} ({})", request.getId(), request.getOperation(), e);
			throw new ValidationException("The captured details could not be read — capture the request again");
		}
	}

	@SneakyThrows
	protected String json(Object value) {

		try {
			return value == null ? null : objectMapper.writeValueAsString(value);
		} catch (Exception e) {
			log.error("Failed to serialise a change-request document of type {}", value.getClass(), e);
			throw new ValidationException("The details could not be processed");
		}
	}

	/** Reads the id the operation targets, refusing rather than acting on a request missing one. */
	@SneakyThrows
	protected String requireTargetId(BackOfficeChangeRequest request) {

		if (request.getTargetId() == null || request.getTargetId().isBlank()) {
			throw new ValidationException("The request does not name what it should change");
		}
		return request.getTargetId();
	}

	/** Reads the client the operation targets, refusing rather than acting on a request missing one. */
	@SneakyThrows
	protected String requireClientId(BackOfficeChangeRequest request) {

		if (request.getClientId() == null || request.getClientId().isBlank()) {
			throw new ValidationException("The request does not name the client it applies to");
		}
		return request.getClientId();
	}
}
