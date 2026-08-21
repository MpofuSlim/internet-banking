package zw.co.innbucks.online.banking.controller;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ModelAttribute;
import zw.co.innbucks.core.exception.ValidationException;

import java.time.Duration;

// Ordered ABOVE core's DefaultExceptionHandler (both are component-scanned) so the handlers here
// deterministically win where the two overlap — advice precedence between unordered beans is
// registration order, which is not something to bank on.
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE)
@ControllerAdvice
public class GlobalControllerAdvice {

	@Value("${server.servlet.session.timeout}")
	private Duration sessionTimeout;

	@ModelAttribute
	public void addAttributes(Model model) {
		model.addAttribute("sessionTimeoutMillis", sessionTimeout.toMillis());
	}

	/**
	 * The loser of an optimistic-lock race (@Version on Transaction, BackOfficeReview) —
	 * two approvers actioning the same request concurrently. State stays consistent; the
	 * loser just needs a refresh, not a raw 500.
	 */
	@ExceptionHandler(ObjectOptimisticLockingFailureException.class)
	public ResponseEntity<String> handleOptimisticLockingFailure(ObjectOptimisticLockingFailureException ex) {

		log.warn("Optimistic lock conflict on {} {}", ex.getPersistentClassName(), ex.getIdentifier());
		return new ResponseEntity<>(
				"This request was just actioned by someone else. Refresh the page to see its latest state.",
				HttpStatus.CONFLICT);
	}

	/**
	 * Overrides core's DefaultExceptionHandler for ValidationException only to change the LOG LEVEL:
	 * these are expected user mistakes (a mistyped OTP, the beneficiary limit), and at ERROR they
	 * drown the error stream that gets grepped during incidents (220+ entries over four days of
	 * production logs). The response MUST stay byte-identical to core's — a plain-text 400 carrying
	 * the bare message — because helper.js getSafeErrorMessage passes that body through to the toast.
	 */
	@ExceptionHandler(ValidationException.class)
	public ResponseEntity<Object> handleValidationException(ValidationException ex) {

		log.warn("Validation exception received {}", ex.getMessage());
		return new ResponseEntity<>(ex.getMessage(), HttpStatus.BAD_REQUEST);
	}
}
