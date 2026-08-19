package zw.co.innbucks.online.banking.controller.view.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.online.banking.domain.mapper.TransactionMapper;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.TransactionService;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/back-office/transactions/rtgs")
public class BackOfficeRtgsTransactionController {

	private final TransactionService   transactionService;
	private final TransactionMapper    transactionMapper;
	private final SystemSettingService systemSettingService;

	@GetMapping
	public ModelAndView index() {
		var modelView = new ModelAndView("backoffice/transactions/rtgs");
		// The server's live date-window ceiling, handed to the picker so the UI can never offer a
		// range the CSV download would refuse.
		modelView.addObject("maxRangeDays", systemSettingService.getRtgsReviewMaxRangeDays());
		return modelView;
	}

	@GetMapping("/{transactionId}")
	public ModelAndView details(@PathVariable String transactionId) {
		var tranOptional = transactionService.get(transactionId);

		if (tranOptional.isEmpty()) {
			return new ModelAndView("redirect:/back-office/transactions/rtgs");
		}

		var modelView = new ModelAndView("backoffice/transactions/rtgs-details");
		modelView.addObject("transaction", transactionMapper.mapFromDomain(tranOptional.get()));

		return modelView;
	}
}
