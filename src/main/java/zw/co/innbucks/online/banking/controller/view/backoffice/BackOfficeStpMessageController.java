package zw.co.innbucks.online.banking.controller.view.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.online.banking.service.SystemSettingService;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/back-office/stp/messages")
public class BackOfficeStpMessageController {

	private final SystemSettingService systemSettingService;

	@GetMapping
	public ModelAndView index() {

		var modelView = new ModelAndView("backoffice/stp/messages");
		// The server's live date-window ceiling, handed to the picker so the UI can never offer a
		// range the search or the export would refuse (same idiom as the audit search screen).
		modelView.addObject("maxRangeDays", systemSettingService.getStpMessagesMaxRangeDays());
		return modelView;
	}

	/**
	 * Standalone details page rather than a modal: a URL ops can paste into tickets and TrustLink
	 * queries, open beside their other platforms, and that later STP actions (resend/repair) can
	 * grow on. The id is read from the path by the page's controller script.
	 */
	@GetMapping("/{messageId}")
	public ModelAndView details(@PathVariable String messageId) {

		return new ModelAndView("backoffice/stp/message-details");
	}
}
