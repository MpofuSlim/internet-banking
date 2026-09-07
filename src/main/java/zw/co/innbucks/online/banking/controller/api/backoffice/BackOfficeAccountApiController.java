package zw.co.innbucks.online.banking.controller.api.backoffice;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import zw.co.innbucks.core.api.AbstractApi;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.AccountInquiryResponseDto;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.ClientAccountDto;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;
import zw.co.innbucks.online.banking.service.BackOfficeChangeRequestService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.TransactionService;

import java.util.List;
import java.util.Optional;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/accounts")
public class BackOfficeAccountApiController extends AbstractApi<ClientAccountDto, ClientAccount> {

	final TransactionService             transactionService;
	final ClientAccountService           clientAccountService;
	final ClientAccountMapper            mapper;
	final BackOfficeChangeRequestService changeRequestService;

	@GetMapping(value = "/client/{clientId}")
	ResponseEntity<List<ClientAccountDto>> getClientAccounts(@PathVariable String clientId) {

		var clientAccounts = clientAccountService.getClientAccounts(clientId, false);
		return ResponseEntity.ok(mapper.mapFromDomainList(clientAccounts));
	}

	@GetMapping(value = "/{accountNumber}/details")
	ResponseEntity<AccountInquiryResponseDto> getAccountDetails(@PathVariable String accountNumber,
	                                                            @RequestParam(required = false) String clientId) {

		var responseDto = transactionService.getAccountDetailsForLinking(accountNumber, clientId, Optional.empty());
		return ResponseEntity.ok(responseDto);
	}

	/**
	 * Captures the removal of a linked account for approval. Taking an account away from a client is
	 * the same control surface as adding one — it decides which accounts that company's users can see
	 * and pay from — so it waits for a second officer, or applies straight away when dual control is
	 * switched off.
	 */
	@DeleteMapping(value = "/client/{clientId}/account/{accountId}")
	ResponseEntity<ActionResponseDto> unlinkAccount(@PathVariable String clientId,
	                                                @PathVariable String accountId) throws ValidationException {

		// Refuse here rather than letting the capture through on an id that is not this client's: the
		// approval handler would catch it eventually, but only after a checker had spent time on a
		// request that could never apply — and the queue would name an account nobody can identify.
		var account = clientAccountService.getClientAccount(clientId, accountId)
				.orElseThrow(() -> new ValidationException("That account is not linked to this client"));

		return ResponseEntity.ok(changeRequestService.submit(BackOfficeOperation.UNLINK_CLIENT_ACCOUNT,
				clientId, accountId, account.getAccountNumber(), null));
	}

	// Generic AbstractApi get/put/delete operate on the raw entity id with NO tenant scope. Disable
	// them so all access goes through the scoped endpoints above. post() is disabled too: linking an
	// account now runs through the capture endpoint on the onboarding controller, where a second
	// officer decides before a client's users can see or pay from it.
	@Override
	public ResponseEntity<ClientAccountDto> post(@Valid @RequestBody ClientAccountDto api) {
		throw methodNotAllowed();
	}

	@Override
	public ResponseEntity<ClientAccountDto> get(@PathVariable("id") String id) {
		throw methodNotAllowed();
	}

	@Override
	public ResponseEntity<ClientAccountDto> put(@PathVariable("id") String id,
	                                            @Valid @RequestBody ClientAccountDto api) {
		throw methodNotAllowed();
	}

	@Override
	public void delete(@PathVariable("id") String id) {
		throw methodNotAllowed();
	}

	private ResponseStatusException methodNotAllowed() {
		return new ResponseStatusException(HttpStatus.METHOD_NOT_ALLOWED, "Operation not supported");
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
