package zw.co.innbucks.online.banking.controller.api.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.api.AbstractApi;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.online.banking.domain.dto.ClientAccountDto;
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.TransactionService;

import java.util.List;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/client/{clientId}/account")
public class BackOfficeAccountApiController extends AbstractApi<ClientAccountDto, ClientAccount> {

	final TransactionService   transactionService;
	final ClientAccountService clientAccountService;
	final ClientAccountMapper  mapper;

	@GetMapping(value = "/all")
	ResponseEntity<List<ClientAccountDto>> getClientAccounts(@PathVariable String clientId) {

		var clientAccounts = clientAccountService.getClientAccounts(clientId);
		return ResponseEntity.ok(mapper.mapFromDomainList(clientAccounts));
	}

	@GetMapping(value = "/{accountNumber}/details")
	ResponseEntity<ClientAccountDto> getAccountDetails(@PathVariable String clientId,
	                                                   @PathVariable String accountNumber) {

		var accountDetail = transactionService.getAccountDetails(accountNumber);
		return ResponseEntity.ok(mapper.mapFromDomain(accountDetail));
	}

	@Override
	protected JpaCrudService<ClientAccount> getService() {

		return clientAccountService;
	}

	@Override
	protected BaseMapper<ClientAccountDto, ClientAccount> getMapper() {

		return mapper;
	}
}
