package zw.co.innbucks.online.banking.service.impl;

import feign.FeignException;
import org.slf4j.Logger;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.exception.ValidationException;

import java.util.function.Supplier;

/**
 * Shared error shaping for the back office trustlink proxies (STP entries, holiday calendar).
 * <p>
 * Trustlink rejects a bad request with a 400 whose body IS the user-safe message (core's
 * DefaultExceptionHandler renders a ValidationException as the bare string) — "A holiday already
 * exists for 2026-12-25" must reach the ops user as written. Flattening it into "unavailable,
 * try again later" sends them retrying a rejection that can never succeed and escalating an
 * outage that does not exist. A 404 gets the caller's not-found wording for the same reason:
 * "this does not exist" and "the service is down" call for opposite reactions.
 * <p>
 * Everything else (connectivity, 5xx) stays behind the generic message: Feign's own text carries
 * upstream URLs and response bodies — never worth putting in front of a user, always worth
 * having in the log.
 */
final class TrustlinkCalls {

	/** A validation message is one short sentence; anything longer is not one. */
	private static final int MAX_RELAYED_LENGTH = 300;

	private TrustlinkCalls() {
	}

	static <T> T call(Logger log, String description, String unavailableMessage, String notFoundMessage,
	                  Supplier<T> upstreamCall) throws ValidationException {

		try {
			return upstreamCall.get();
		} catch (FeignException e) {
			log.error("Trustlink call failed [{}] (status {}): {}", description, e.status(), e.getMessage(), e);
			throw new ValidationException(userMessage(e, unavailableMessage, notFoundMessage));
		} catch (Exception e) {
			log.error("Trustlink call failed [{}]: {}", description, e.getMessage(), e);
			throw new ValidationException(unavailableMessage);
		}
	}

	private static String userMessage(FeignException e, String unavailableMessage, String notFoundMessage) {

		if (e.status() == 404) {
			return notFoundMessage;
		}

		if (e.status() == 400) {
			var body = e.contentUTF8();
			if (isBareMessage(body)) {
				return body.trim();
			}
		}

		return unavailableMessage;
	}

	/**
	 * Only a bare text body is relayable. A JSON- or HTML-shaped body is some other 400 (bean
	 * validation, an upstream pass-through) whose shape was never written for an end user.
	 */
	private static boolean isBareMessage(String body) {

		if (!StringUtils.hasText(body)) {
			return false;
		}

		var text = body.trim();
		return text.length() <= MAX_RELAYED_LENGTH
				&& !text.startsWith("{") && !text.startsWith("[") && !text.startsWith("<");
	}
}
