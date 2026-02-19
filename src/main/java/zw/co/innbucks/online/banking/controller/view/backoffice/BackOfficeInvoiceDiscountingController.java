package zw.co.innbucks.online.banking.controller.view.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.online.banking.domain.mapper.InvoiceMapper;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingService;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/back-office/invoice-discounting")
public class BackOfficeInvoiceDiscountingController {

	private final InvoiceDiscountingService service;
	private final InvoiceMapper             mapper;

	@GetMapping
	public ModelAndView index() {
		return new ModelAndView("backoffice/invoices/invoices");
	}

	@GetMapping("/{invoiceId}")
	public ModelAndView invoiceDetails(@PathVariable String invoiceId) {

		var invoiceOptional = service.get(invoiceId);

		if (invoiceOptional.isEmpty()) {
			return new ModelAndView("redirect:/back-office/invoice-discounting");
		}

		var modelView = new ModelAndView("backoffice/invoices/invoice-details");
		modelView.addObject("invoice", mapper.mapFromDomain(invoiceOptional.get()));

		return modelView;
	}
}
