package zw.co.innbucks.online.banking.controller.view.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.online.banking.domain.mapper.DebtorMapper;
import zw.co.innbucks.online.banking.service.DebtorService;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/back-office/debtors")
public class BackOfficeDebtorController {

	private final DebtorService service;
	private final DebtorMapper  mapper;

	@GetMapping
	public ModelAndView index() {
		return new ModelAndView("backoffice/invoices/debtors");
	}

	@GetMapping("/{debtorId}")
	public ModelAndView debtorDetails(@PathVariable String debtorId) {

		var debtorOptional = service.get(debtorId);

		if (debtorOptional.isEmpty()) {
			return new ModelAndView("redirect:/back-office/debtors");
		}

		var modelView = new ModelAndView("backoffice/invoices/debtor-details");
		modelView.addObject("debtor", mapper.mapFromDomain(debtorOptional.get()));

		return modelView;
	}
}
