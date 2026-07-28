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
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.online.banking.domain.mapper.ServiceRequestBatchMapper;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ServiceRequestBatchService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.math.BigDecimal;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/service-request-batches")
public class ClientServiceRequestBatchController {

	protected final ClientAccountMapper        accountMapper;
	protected final ClientAccountService       accountService;
	protected final ServiceRequestBatchMapper  batchMapper;
	protected final ServiceRequestBatchService batchService;
	protected final ClientFeatureService clientFeatureService;

	@GetMapping
	public ModelAndView index() {

		// Hiding the nav link does not stop direct navigation. Without this the client could fill in the
		// whole form and only be refused on submit, losing the work. Mirrors the ZIPIT flag guard.
		if (!clientFeatureService.isEnabledForCurrentClient(ClientFeature.CASH_REQUEST_BATCHES)) {
			return new ModelAndView("redirect:/");
		}


		var modelView = new ModelAndView("client/service-request-batches");
		modelView.addObject("clientId", WebUtil.getParticipantId());
		var requestAccounts = accountService.getClientReadOnlyAccounts(WebUtil.getParticipantId());
		var feeAccounts = accountService.getClientAccounts(WebUtil.getParticipantId(), false);
		modelView.addObject("requestAccounts", accountMapper.mapFromDomainList(requestAccounts));
		modelView.addObject("feeAccounts", accountMapper.mapFromDomainList(feeAccounts));
		return modelView;
	}

	@GetMapping("/{batchId}")
	public ModelAndView batchDetails(@PathVariable String batchId, RedirectAttributes redirectAttributes) {

		var modelView = new ModelAndView("client/service-request-batch-details");
		var batchOptional = batchService.getClientBatch(WebUtil.getParticipantId(), batchId);

		//getClientBatch already scopes to the current client; empty means not found or not owned. Send the
		//user back to their list with a toast (via the layout flash bridge) — the old "error/404" view name
		//has no template, so it fell through to a generic error.
		if (batchOptional.isEmpty()) {
			redirectAttributes.addFlashAttribute("flashError", "Batch not found");
			return new ModelAndView("redirect:/service-request-batches");
		}

		var batchDto = batchMapper.mapFromDomain(batchOptional.get());

		//summary fields are derived from the child instructions (not stored on the parent). Headline is
		//the full uploaded total/count; the split shows Submitted (approved) vs Rejected outcomes.
		var instructions = batchService.listBatchInstructions(batchId);
		BigDecimal total = BigDecimal.ZERO, submitted = BigDecimal.ZERO, rejected = BigDecimal.ZERO;
		long submittedCount = 0, rejectedCount = 0;
		for (var instruction : instructions) {
			var amount = instruction.getAmount() == null ? BigDecimal.ZERO : instruction.getAmount();
			total = total.add(amount);
			if (instruction.getStatus() == TranStatus.COMPLETED) {
				submitted = submitted.add(amount);
				submittedCount++;
			} else if (instruction.getStatus() == TranStatus.REJECTED) {
				rejected = rejected.add(amount);
				rejectedCount++;
			}
		}
		batchDto.setTotalAmount(total);
		batchDto.setInstructionCount(instructions.size());
		batchDto.setSubmittedAmount(submitted);
		batchDto.setSubmittedCount(submittedCount);
		batchDto.setRejectedAmount(rejected);
		batchDto.setRejectedCount(rejectedCount);

		modelView.addObject("batch", batchDto);
		return modelView;
	}

}
