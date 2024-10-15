package zw.co.innbucks.online.banking.controller.api.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.dto.profile.BalanceInquiryResponse;
import zw.co.innbucks.core.dto.profile.StatementDto;
import zw.co.innbucks.online.banking.domain.dto.ClientAccountDto;
import zw.co.innbucks.online.banking.domain.enums.ReportType;
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.FileExportService;
import zw.co.innbucks.online.banking.service.TransactionService;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.springframework.http.ResponseEntity.ok;
import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/client/{clientId}/account/")
public class ClientAccountApiController {

	final ClientAccountMapper  mapper;
	final FileExportService    fileExportService;
	final TransactionService   transactionService;
	final ClientAccountService clientAccountService;

	@GetMapping(value = "{accountId}/balance")
	ResponseEntity<BalanceInquiryResponse> getAccountBalance(@PathVariable String clientId,
	                                                         @PathVariable String accountId) {

		//todo validate clientId if user is client and return error if client does not match
		return ResponseEntity.ok(clientAccountService.getAccountBalance(clientId, accountId));
	}

	@GetMapping(value = {"{accountId}/statement", "{accountId}/statement/{startDate}/{endDate}"})
	ResponseEntity<StatementDto> getAccountStatement(@PathVariable String clientId,
	                                                 @PathVariable String accountId,
	                                                 @DateTimeFormat(pattern = "yyyy-MM-dd")
	                                                 @PathVariable Optional<LocalDate> startDate,
	                                                 @DateTimeFormat(pattern = "yyyy-MM-dd")
	                                                 @PathVariable Optional<LocalDate> endDate) {

		//todo validate clientId if user is client and return error if client does not match
		var accountStatement = clientAccountService.getAccountStatement(clientId, accountId, startDate, endDate);
		return ResponseEntity.ok(accountStatement);
	}

	@GetMapping(value = "{accountId}/details")
	ResponseEntity<ClientAccountDto> getAccountDetails(@PathVariable String clientId,
	                                                   @PathVariable String accountId) {


		//todo validate clientId if user is client and return error if client does not match
		var accountDetailsDto = clientAccountService.getClientAccountDetails(clientId, accountId);
		return ResponseEntity.ok(mapper.mapFromDomain(accountDetailsDto));
	}

	@GetMapping(value = "{accountNumber}/inquiry")
	ResponseEntity<ClientAccountDto> processAccountInquiry(@PathVariable String clientId,
	                                                       @PathVariable String accountNumber) {

		var accountDetail = transactionService.getAccountDetails(accountNumber);
		return ResponseEntity.ok(mapper.mapFromDomain(accountDetail));
	}

	@GetMapping(value = "{accountId}/statement/{reference}/download/{reportType}")
	public ResponseEntity<Resource> downloadAccountStatement(@PathVariable String clientId,
	                                                         @PathVariable String accountId,
	                                                         @PathVariable String reference,
	                                                         @PathVariable ReportType reportType) {

		ByteArrayInputStream stream = fileExportService.generateAccountStatement(accountId, reference, reportType);
		InputStreamResource file = new InputStreamResource(stream);
		String filename = String.format("Account-Statement-%s.%s", LocalDateTime.now(),
				reportType.toString().toLowerCase());

		return ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + filename)
				.contentType(MediaType.parseMediaType(String.format("application/%s",
						reportType.toString().toLowerCase())))
				.body(file);
	}

}
