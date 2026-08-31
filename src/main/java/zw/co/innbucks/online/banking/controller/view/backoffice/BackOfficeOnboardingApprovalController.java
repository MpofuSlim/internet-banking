package zw.co.innbucks.online.banking.controller.view.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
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
}
