package zw.co.innbucks.online.banking.controller.view.client;

import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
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
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.util.WebUtil;

import static zw.co.innbucks.core.util.Util.copyNonNullProperties;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/batches")
public class BatchController {

	protected final BatchMapper          batchMapper;
	protected final BatchService         batchService;
	protected final ClientAccountMapper  accountMapper;
	protected final ClientAccountService accountService;
	protected final ParticipantService   participantService;
	protected final TransactionService   transactionService;

	@GetMapping
	public ModelAndView index() {

		var modelView = new ModelAndView("client/batches");
		modelView.addObject("clientId", WebUtil.getParticipantId());
		var accounts = accountService.getClientAccounts(WebUtil.getParticipantId());
		modelView.addObject("accounts", accountMapper.mapFromDomainList(accounts));
		return modelView;
	}

	@SneakyThrows
	@GetMapping(value = "/{batchId}")
	public ModelAndView batchDetails(@PathVariable String batchId) {

		var batchOptional = batchService.getClientBatch(WebUtil.getParticipantId(), batchId);

		//todo redirect to batch page with redirect flash message
		if (batchOptional.isEmpty()) {
			throw new ValidationException("Invalid request");
		}

		var batchDto = batchMapper.mapFromDomain(batchOptional.get());
		var batchTranSummary = transactionService.getBatchTransactionSummary(WebUtil.getParticipantId(),
				batchDto.getId());
		copyNonNullProperties(batchTranSummary, batchDto);

		var modelView = new ModelAndView("client/batch-transactions");
		modelView.addObject("batch", batchDto);

		return modelView;
	}
}
