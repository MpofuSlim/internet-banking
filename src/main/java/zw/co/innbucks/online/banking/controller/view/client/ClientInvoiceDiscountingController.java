package zw.co.innbucks.online.banking.controller.view.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.enums.InvoiceStatus;
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.online.banking.domain.mapper.InvoiceMapper;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.util.WebUtil;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/invoice-discounting")
public class ClientInvoiceDiscountingController {

	protected final SystemSettingService       systemSettingService;
	protected final ServiceConfig              serviceConfig;
	protected final InvoiceMapper              invoiceMapper;
	protected final ClientAccountMapper        accountMapper;
	protected final ClientAccountService       accountService;
	protected final InvoiceDiscountingService   invoiceService;
	protected final ParticipantService         participantService;

	@GetMapping
	public ModelAndView index() {

		if (!isInvoiceDiscountingEnabled()) {
			return new ModelAndView("error/access-denied");
		}

		var modelView = new ModelAndView("client/invoices");
		modelView.addObject("clientId", WebUtil.getParticipantId());
		return modelView;
	}

	@GetMapping("/new")
	public ModelAndView newInvoice(@RequestParam(value = "from", required = false) String fromInvoiceId) {

		if (!isInvoiceDiscountingEnabled()) {
			return new ModelAndView("error/access-denied");
		}

		var modelView = new ModelAndView("client/invoice-form");
		modelView.addObject("clientId", WebUtil.getParticipantId());

		// optional resubmit prefill — load source invoice if it belongs to current client and is in a
		// terminal status that allows reuse (REJECTED / CANCELLED). Other statuses are ignored silently
		// so a tampered URL can't bypass the check or leak invoice data.
		if (StringUtils.hasText(fromInvoiceId)) {
			invoiceService.get(fromInvoiceId)
					.filter(inv -> WebUtil.getParticipantId().equals(inv.getClientId()))
					.filter(inv -> inv.getStatus() == InvoiceStatus.REJECTED
							|| inv.getStatus() == InvoiceStatus.CANCELLED)
					.ifPresent(inv -> modelView.addObject("prefill", invoiceMapper.mapFromDomain(inv)));
		}

		// load bank accounts for settlement account dropdown — wallets cannot
		// receive discounted funds, so they're filtered out here.
		var accounts = accountService.getClientAccounts(WebUtil.getParticipantId(), false)
				.stream()
				.filter(a -> !"WALLET".equalsIgnoreCase(a.getAccountType()))
				.toList();
		modelView.addObject("accounts", accountMapper.mapFromDomainList(accounts));

		// load participant details for auto-populating issuer fields
		var participantOptional = participantService.get(WebUtil.getParticipantId());
		participantOptional.ifPresent(p -> modelView.addObject("participant", p));

		// indicative pricing rates from system settings
		modelView.addObject("defaultDiscountRate", systemSettingService.getInvoiceDiscountingDefaultDiscountRate());
		modelView.addObject("defaultFeeRate", systemSettingService.getInvoiceDiscountingDefaultFeeRate());

		// recourse terms the initiator must accept on the summary step
		modelView.addObject("recourseTerms", systemSettingService.getInvoiceDiscountingRecourseTerms());

		// date pickers: today as upper bound for issue date,
		// today + minTenorDays as lower bound for due date
		var today = java.time.LocalDate.now();
		modelView.addObject("today", today.toString());
		modelView.addObject("minDueDate",
				today.plusDays(systemSettingService.getInvoiceDiscountingMinTenorDays()).toString());

		// supplier facility headroom — shown above the wizard so initiator sees capacity before submitting
		modelView.addObject("facilityHeadroom",
				invoiceService.getFacilityHeadroom(WebUtil.getParticipantId()));
		// the facility is denominated in the configured limit currency — used to prefix the headroom figures
		modelView.addObject("facilityCurrency", serviceConfig.getInvoiceDiscountingLimitCurrency());

		return modelView;
	}

	@GetMapping("/{invoiceId}")
	public ModelAndView viewInvoice(@PathVariable String invoiceId) {

		if (!isInvoiceDiscountingEnabled()) {
			return new ModelAndView("error/access-denied");
		}

		var modelView = new ModelAndView("client/invoice-details");
		var invoiceOptional = invoiceService.get(invoiceId);

		if (invoiceOptional.isEmpty()) {
			modelView.setViewName("error/page-not-found");
			return modelView;
		}

		var invoice = invoiceOptional.get();

		// verify invoice belongs to current client
		if (!invoice.getClientId().equals(WebUtil.getParticipantId())) {
			modelView.setViewName("error/access-denied");
			return modelView;
		}

		modelView.addObject("invoice", invoiceMapper.mapFromDomain(invoice));

		// live recourse wording shown to approvers in the authorization modal; the binding
		// snapshot is taken server-side when the final approver accepts
		modelView.addObject("recourseTerms", systemSettingService.getInvoiceDiscountingRecourseTerms());
		return modelView;
	}

	private boolean isInvoiceDiscountingEnabled() {
		return participantService.get(WebUtil.getParticipantId())
				.map(p -> p.isInvoiceDiscountingSupplierEnabled())
				.orElse(false);
	}
}
