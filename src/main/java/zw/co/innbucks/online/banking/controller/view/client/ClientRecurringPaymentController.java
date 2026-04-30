package zw.co.innbucks.online.banking.controller.view.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import zw.co.innbucks.core.model.BankTranType;
import zw.co.innbucks.online.banking.domain.mapper.RecurringPaymentMapper;
import zw.co.innbucks.online.banking.service.AuthProfileService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.RecurringPaymentService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.Optional;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/recurring-payments")
public class ClientRecurringPaymentController {

	private final RecurringPaymentService recurringPaymentService;
	private final RecurringPaymentMapper  recurringPaymentMapper;
	private final AuthProfileService      authProfileService;
	private final ClientAccountService    clientAccountService;

	@GetMapping
	public ModelAndView index() {
		var modelView = new ModelAndView("client/recurring-payments");
		modelView.addObject("clientId", WebUtil.getParticipantId());

		var rtgsBanks = authProfileService.getBanksByTranType(Optional.of(BankTranType.RTGS));
		modelView.addObject("rtgsBanks", rtgsBanks);

		var accounts = clientAccountService.getClientAccounts(WebUtil.getParticipantId(), false);
		modelView.addObject("accounts", accounts);

		return modelView;
	}

	@GetMapping(value = "/{paymentId}")
	public ModelAndView details(@PathVariable String paymentId,
	                            RedirectAttributes redirectAttributes) {

		var scheduleOptional = recurringPaymentService.getClientRecurringPayment(
				WebUtil.getParticipantId(), paymentId);

		if (scheduleOptional.isEmpty()) {
			redirectAttributes.addFlashAttribute("error", "Recurring payment not found");
			return new ModelAndView("redirect:/recurring-payments");
		}

		var dto = recurringPaymentMapper.mapFromDomain(scheduleOptional.get());
		dto.setExecutionSummary(recurringPaymentService.getExecutionSummary(
				WebUtil.getParticipantId(), paymentId));

		var modelView = new ModelAndView("client/recurring-payment-details");
		modelView.addObject("recurringPayment", dto);
		return modelView;
	}
}
