package zw.co.innbucks.online.banking.controller;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ModelAttribute;

import java.time.Duration;

@Slf4j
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
}
