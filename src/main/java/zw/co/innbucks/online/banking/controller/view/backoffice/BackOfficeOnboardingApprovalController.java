package zw.co.innbucks.online.banking.controller.view.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;

/**
 * The checker's queue of captured client changes.
 *
 * <p>One page for both approval families rather than one per family: the operation column and the
 * target already say which is which, and splitting them would mean a checker who holds both
 * authorities has two places to look and no single answer to "is there anything waiting?".
 */
@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/back-office/onboarding/approvals")
public class BackOfficeOnboardingApprovalController {

	@GetMapping
	public ModelAndView index() {

		return new ModelAndView("backoffice/onboarding/approvals");
	}

	/**
	 * Standalone details page rather than a modal, matching the STP queue it is modelled on. Three
	 * reasons, and the first is the one that decides it: the approvers' notification has to link to
	 * the request itself, and a modal has no address to link to — without this the email can only
	 * drop a checker on the queue to go and find the row. It also gives the four-eyes record
	 * (captured by, decided, the reason) and a wide old/new diff somewhere to live without an inner
	 * scrollbar, and it reads better than a scrollable modal on a phone.
	 *
	 * <p>The id is read from the path by the page's controller script.
	 */
	@GetMapping("/{requestId}")
	public ModelAndView details(@PathVariable String requestId) {

		return new ModelAndView("backoffice/onboarding/approval-details");
	}
}
