package zw.co.innbucks.online.banking.controller.view.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.mapper.InvoiceMapper;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingService;
import zw.co.innbucks.online.banking.service.SystemSettingService;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/back-office/invoice-discounting")
public class BackOfficeInvoiceDiscountingController {

	private final InvoiceDiscountingService service;
	private final InvoiceMapper             mapper;
	private final ServiceConfig             serviceConfig;
	private final SystemSettingService      systemSettingService;

	@GetMapping
	public ModelAndView index() {

		var modelView = new ModelAndView("backoffice/invoices/invoices");
		// The server's live date-window ceiling, handed to the picker so the UI can never offer a
		// range the list or the export would refuse (same idiom as the STP messages screen).
		modelView.addObject("maxRangeDays", systemSettingService.getInvoiceDiscountingExportMaxRangeDays());
		return modelView;
	}

	@GetMapping("/{invoiceId}")
	public ModelAndView invoiceDetails(@PathVariable String invoiceId) {

		var invoiceOptional = service.getForBackOffice(invoiceId);

		if (invoiceOptional.isEmpty()) {
			return new ModelAndView("redirect:/back-office/invoice-discounting");
		}

		var modelView = new ModelAndView("backoffice/invoices/invoice-details");
		modelView.addObject("invoice", mapper.mapFromDomain(invoiceOptional.get()));
		// The DTO masks the settlement account (it is what reaches client-facing wire formats),
		// but the reviewer must be able to CHECK it — a failed disbursement's diagnostic is
		// "loan account equals settlement account", unverifiable against a masked value. The
		// full number goes to this back-office view only, off the entity (TT shows its source
		// account the same way).
		modelView.addObject("settlementAccountFull", invoiceOptional.get().getSettlementAccount());
		// the live attempt ceiling, so the disbursement card reads "Attempt 3 of 5" against the
		// same number the job enforces rather than a figure hardcoded in the page
		modelView.addObject("maxDisbursementAttempts", serviceConfig.getInvoiceDisbursementMaxAttempts());

		return modelView;
	}
}
