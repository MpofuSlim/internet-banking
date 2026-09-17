package zw.co.innbucks.online.banking.controller.view.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.mapper.InvoiceMapper;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.util.WebUtil;

/**
 * The DEBTOR's (anchor's) invoice-confirmation pages: the list of invoices suppliers have raised against
 * the signed-in company, and one invoice with its documents and the confirm/decline decision.
 *
 * Gated like the supplier's pages, with the DEBTOR enablement in place of the supplier one: the feature
 * matrix (type-level kill switch) sends them home with a toast, and a client credit has not enabled as
 * a debtor gets an access-denied page. Hiding the nav entry is presentation; this is the guard.
 */
@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/invoice-confirmations")
public class ClientInvoiceConfirmationController {

	protected final InvoiceMapper             invoiceMapper;
	protected final InvoiceDiscountingService invoiceService;
	protected final ParticipantService        participantService;
	protected final ClientFeatureService      clientFeatureService;

	@GetMapping
	public ModelAndView index(RedirectAttributes redirectAttributes) {

		if (!clientFeatureService.isEnabledForCurrentClient(ClientFeature.INVOICE_DISCOUNTING)) {
			return featureOff(redirectAttributes);
		}
		if (!isDebtorEnabled()) {
			return new ModelAndView("error/access-denied");
		}

		var modelView = new ModelAndView("client/invoice-confirmations");
		modelView.addObject("clientId", WebUtil.getParticipantId());
		return modelView;
	}

	@GetMapping("/{invoiceId}")
	public ModelAndView viewInvoice(@PathVariable String invoiceId, RedirectAttributes redirectAttributes) {

		if (!clientFeatureService.isEnabledForCurrentClient(ClientFeature.INVOICE_DISCOUNTING)) {
			return featureOff(redirectAttributes);
		}
		if (!isDebtorEnabled()) {
			return new ModelAndView("error/access-denied");
		}

		var modelView = new ModelAndView("client/invoice-confirmation-details");
		try {
			// Debtor-scoped in the service: an invoice raised against another company is not found.
			modelView.addObject("invoice", invoiceMapper.mapForDebtor(invoiceService.getDebtorInvoice(invoiceId)));
		} catch (Exception exception) {
			modelView.setViewName("error/page-not-found");
		}
		return modelView;
	}

	/** Debtor-enabled company AND a user who may confirm there — the pages exist for nobody else. */
	private boolean isDebtorEnabled() {
		return zw.co.innbucks.online.banking.controller.ClientControllerAdvice.canConfirmInvoices()
				&& participantService.get(WebUtil.getParticipantId())
				.map(Participant::isInvoiceDiscountingDebtorEnabled)
				.orElse(false);
	}

	/** A withdrawn feature reached by direct URL: send them home with a toast rather than a silent bounce. */
	private ModelAndView featureOff(RedirectAttributes redirectAttributes) {

		redirectAttributes.addFlashAttribute("flashError", "Invoice discounting is not available on your profile.");
		return new ModelAndView("redirect:/");
	}
}
