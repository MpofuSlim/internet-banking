package zw.co.innbucks.online.banking.controller.view.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.TransactionService;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/back-office/transactions/telegraphic-transfer")
public class BackOfficeTelegraphicTransferController {

	private final TransactionService   transactionService;
	private final SystemSettingService systemSettingService;

	@GetMapping
	public ModelAndView index() {
		var modelView = new ModelAndView("backoffice/telegraphic-transfer/list");
		// The server's live date-window ceiling, handed to the picker so the UI can never offer a
		// range the CSV report would refuse.
		modelView.addObject("maxRangeDays", systemSettingService.getTelegraphicTransferMaxRangeDays());
		return modelView;
	}

	@GetMapping("/{transactionId}")
	public ModelAndView details(@PathVariable String transactionId) {

		var transactionOptional = transactionService.get(transactionId);

		if (transactionOptional.isEmpty()
				|| ExtendedType.TELEGRAPHIC != transactionOptional.get().getExtendedType()) {
			return new ModelAndView("redirect:/back-office/transactions/telegraphic-transfer");
		}

		var modelView = new ModelAndView("backoffice/telegraphic-transfer/details");
		// The TT form data the template renders is loaded on demand, not as a JPA association.
		modelView.addObject("transaction",
				transactionService.withTelegraphicTransferDetails(transactionOptional.get()));
		return modelView;
	}
}
