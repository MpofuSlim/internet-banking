package zw.co.innbucks.online.banking.controller.view.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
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

	@GetMapping
	public ModelAndView index() {

		var modelView = new ModelAndView("client/service-requests");
		modelView.addObject("clientId", WebUtil.getParticipantId());
		var requestAccounts = accountService.getClientReadOnlyAccounts(WebUtil.getParticipantId());
		var feeAccounts = accountService.getClientAccounts(WebUtil.getParticipantId(), false);
		modelView.addObject("requestAccounts", accountMapper.mapFromDomainList(requestAccounts));
		modelView.addObject("feeAccounts", accountMapper.mapFromDomainList(feeAccounts));
		return modelView;
	}

	@GetMapping("/{requestId}")
	public ModelAndView viewRequest(@PathVariable String requestId) {

		var modelView = new ModelAndView("client/service-request-detail");
		var requestOptional = serviceRequestService.get(requestId);

		if (requestOptional.isEmpty()) {
			modelView.setViewName("error/404");
			return modelView;
		}

		var serviceRequest = requestOptional.get();

		//verify request belongs to current client
		if (!serviceRequest.getClientId().equals(WebUtil.getParticipantId())) {
			modelView.setViewName("error/403");
			return modelView;
		}

		modelView.addObject("request", serviceRequestMapper.mapFromDomain(serviceRequest));
		return modelView;
	}

}
