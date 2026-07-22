package zw.co.innbucks.online.banking.controller.view.client;

import lombok.RequiredArgsConstructor;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import zw.co.innbucks.online.banking.domain.mapper.BatchMapper;
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.online.banking.service.BatchService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.util.WebUtil;

import static zw.co.innbucks.core.util.Util.copyNonNullProperties;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = {"/batch-payments", "/batches"})
public class ClientBatchPaymentController {

	protected final BatchMapper          batchMapper;
	protected final BatchService         batchService;
	protected final ClientAccountMapper  accountMapper;
	protected final ClientAccountService accountService;
	protected final TransactionService   transactionService;
	protected final ClientFeatureService clientFeatureService;

	@GetMapping
	public ModelAndView index() {

		// Hiding the nav link does not stop direct navigation. Without this the client could fill in the
		// whole form and only be refused on submit, losing the work. Mirrors the ZIPIT flag guard.
		if (!clientFeatureService.isEnabledForCurrentClient(ClientFeature.BATCH_PAYMENTS)) {
			return new ModelAndView("redirect:/");
		}


		var modelView = new ModelAndView("client/batch-payments");
		modelView.addObject("clientId", WebUtil.getParticipantId());
		var accounts = accountService.getClientAccounts(WebUtil.getParticipantId(), true);
		modelView.addObject("accounts", accountMapper.mapFromDomainList(accounts));
		return modelView;
	}

	@SneakyThrows
	@GetMapping(value = "/{batchId}")
	public ModelAndView batchDetails(@PathVariable String batchId, RedirectAttributes redirectAttributes) {

		var batchOptional = batchService.getClientBatch(WebUtil.getParticipantId(), batchId);

		if (batchOptional.isEmpty()) {
			// "flashError" is the key the layout flash→toast bridge reads; the old "error" key was
			// never rendered, so the redirect landed silently.
			redirectAttributes.addFlashAttribute("flashError", "Batch not found");
			return new ModelAndView("redirect:/batch-payments");
		}

		var batchDto = batchMapper.mapFromDomain(batchOptional.get());
		var batchTranSummary = transactionService.getBatchTransactionSummary(WebUtil.getParticipantId(),
				batchDto.getId());
		copyNonNullProperties(batchTranSummary, batchDto);

		var modelView = new ModelAndView("client/batch-payment-details");
		modelView.addObject("batch", batchDto);

		return modelView;
	}
}
