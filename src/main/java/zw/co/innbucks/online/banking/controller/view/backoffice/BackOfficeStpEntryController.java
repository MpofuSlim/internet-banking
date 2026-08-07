package zw.co.innbucks.online.banking.controller.view.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/back-office/stp/entries")
public class BackOfficeStpEntryController {

	@GetMapping
	public ModelAndView index() {

		return new ModelAndView("backoffice/stp/entries");
	}

	/**
	 * Standalone details page rather than a modal: a URL ops can paste into tickets and TrustLink
	 * queries, open beside their other platforms, and that later STP actions (resend/repair) can
	 * grow on. The id is read from the path by the page's controller script.
	 */
	@GetMapping("/{entryId}")
	public ModelAndView details(@PathVariable String entryId) {

		return new ModelAndView("backoffice/stp/entry-details");
	}
}
