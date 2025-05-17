package zw.co.innbucks.online.banking.controller.view.client;

import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.core.exception.ValidationException;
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
public class BatchPaymentController {

	protected final BatchMapper          batchMapper;
	protected final BatchService         batchService;
	protected final ClientAccountMapper  accountMapper;
	protected final ClientAccountService accountService;
	protected final TransactionService   transactionService;

	@GetMapping
	public ModelAndView index() {

		var modelView = new ModelAndView("client/batch-payments");
		modelView.addObject("clientId", WebUtil.getParticipantId());
		var accounts = accountService.getClientAccounts(WebUtil.getParticipantId());
		modelView.addObject("accounts", accountMapper.mapFromDomainList(accounts));
		return modelView;
	}

	@SneakyThrows
	@GetMapping(value = "/{batchId}")
	public ModelAndView batchDetails(@PathVariable String batchId) {

		var batch = batchService.getAndValidateClientBatch(WebUtil.getParticipantId(), batchId);
		var batchDto = batchMapper.mapFromDomain(batch);
		var batchTranSummary = transactionService.getBatchTransactionSummary(WebUtil.getParticipantId(),
				batchDto.getId());
		copyNonNullProperties(batchTranSummary, batchDto);

		var modelView = new ModelAndView("client/batch-payment-details");
		modelView.addObject("batch", batchDto);

		return modelView;
	}
}
