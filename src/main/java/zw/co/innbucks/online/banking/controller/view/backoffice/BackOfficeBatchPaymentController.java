package zw.co.innbucks.online.banking.controller.view.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.mapper.BatchMapper;
import zw.co.innbucks.online.banking.service.BatchService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.util.WebUtil;

import static zw.co.innbucks.core.util.Util.copyNonNullProperties;

/**
 * Back Office Batch Payment View Controller.
 * Handles view rendering for batch payment pages in the back office section.
 */
@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/back-office/batch-payments")
public class BackOfficeBatchPaymentController {

	protected final ServiceConfig        serviceConfig;
	protected final BatchMapper          batchMapper;
	protected final BatchService         batchService;
	protected final TransactionService   transactionService;
	protected final SystemSettingService systemSettingService;

	@GetMapping
	public ModelAndView index() {
		var modelView = new ModelAndView("backoffice/retail/batch-payments");
		modelView.addObject("currencies", serviceConfig.getMultiSourceBatchCurrencies());
		modelView.addObject("accountBranches", systemSettingService.getAccountBranches());
		return modelView;
	}

	@GetMapping("/{batchId}")
	public ModelAndView batchDetails(@PathVariable String batchId, RedirectAttributes redirectAttributes) {

		var batchOptional = batchService.getClientBatch(WebUtil.getParticipantId(), batchId);

		// Treat a cross-department batch as not-found — don't reveal another team's work.
		if (batchOptional.isEmpty() || !WebUtil.hasGroupAccess(batchOptional.get().getGroupId())) {
			redirectAttributes.addFlashAttribute("flashError", "Batch not found");
			return new ModelAndView("redirect:/back-office/batch-payments");
		}

		var batchDto = batchMapper.mapFromDomain(batchOptional.get());
		var batchTranSummary = transactionService.getBatchTransactionSummary(
				WebUtil.getParticipantId(), batchDto.getId());
		copyNonNullProperties(batchTranSummary, batchDto);

		var modelView = new ModelAndView("backoffice/retail/batch-payment-details");
		modelView.addObject("batch", batchDto);

		return modelView;
	}
}
