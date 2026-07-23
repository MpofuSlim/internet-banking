package zw.co.innbucks.online.banking.controller.view.client;

import lombok.RequiredArgsConstructor;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.online.banking.domain.mapper.ServiceRequestMapper;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ServiceRequestService;
import zw.co.innbucks.online.banking.util.WebUtil;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/service-requests")
public class ClientServiceRequestController {

	protected final ClientAccountMapper    accountMapper;
	protected final ClientAccountService   accountService;
	protected final ServiceRequestMapper   serviceRequestMapper;
	protected final ServiceRequestService  serviceRequestService;
	protected final ClientFeatureService clientFeatureService;

	@GetMapping
	public ModelAndView index() {

		// Hiding the nav link does not stop direct navigation. Without this the client could fill in the
		// whole form and only be refused on submit, losing the work. Mirrors the ZIPIT flag guard.
		if (!clientFeatureService.isEnabledForCurrentClient(ClientFeature.SERVICE_REQUESTS)) {
			return new ModelAndView("redirect:/");
		}


		var modelView = new ModelAndView("client/service-requests");
		modelView.addObject("clientId", WebUtil.getParticipantId());
		var requestAccounts = accountService.getClientReadOnlyAccounts(WebUtil.getParticipantId());
		var feeAccounts = accountService.getClientAccounts(WebUtil.getParticipantId(), false);
		modelView.addObject("requestAccounts", accountMapper.mapFromDomainList(requestAccounts));
		modelView.addObject("feeAccounts", accountMapper.mapFromDomainList(feeAccounts));
		return modelView;
	}

	@GetMapping("/{requestId}")
	public ModelAndView viewRequest(@PathVariable String requestId, RedirectAttributes redirectAttributes) {

		var requestOptional = serviceRequestService.get(requestId);

		// Not found OR not owned → back to the list with a toast (via the layout flash bridge). Treating
		// both as "not found" avoids leaking that the id exists for another client, and replaces the old
		// error/404 + error/403 view names, which have no matching templates.
		if (requestOptional.isEmpty()
				|| !requestOptional.get().getClientId().equals(WebUtil.getParticipantId())) {
			redirectAttributes.addFlashAttribute("flashError", "Service request not found");
			return new ModelAndView("redirect:/service-requests");
		}

		var modelView = new ModelAndView("client/service-request-detail");
		modelView.addObject("request", serviceRequestMapper.mapFromDomain(requestOptional.get()));
		return modelView;
	}

}
