package zw.co.innbucks.online.banking.controller.api.backoffice;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.online.banking.domain.dto.AddDebtorSupplierDto;
import zw.co.innbucks.online.banking.domain.dto.DebtorSupplierDto;
import zw.co.innbucks.online.banking.domain.dto.SupplierCandidateDto;
import zw.co.innbucks.online.banking.service.DebtorSupplierService;

import java.util.List;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

/**
 * An anchor's approved supplier list, managed from the debtor corporate's invoice-discounting tab.
 *
 * Reads are gated in SecurityConfig on INVOICE_DISCOUNTING_VIEW (the same authority as the tab itself);
 * the two writes on INVOICE_DISCOUNTING_LIMITS_MANAGE — who a debtor accepts invoices from is a
 * facility-sizing decision, made by the same people who set the limits.
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/client/{clientId}/invoice-discounting/suppliers")
public class BackOfficeDebtorSupplierApiController {

	private final DebtorSupplierService debtorSupplierService;

	@GetMapping
	ResponseEntity<List<DebtorSupplierDto>> list(@PathVariable String clientId) {
		return ResponseEntity.ok(debtorSupplierService.getApprovedSuppliers(clientId));
	}

	/** The corporates still available to add — the add modal's picker. */
	@GetMapping("/candidates")
	ResponseEntity<List<SupplierCandidateDto>> candidates(@PathVariable String clientId) {
		return ResponseEntity.ok(debtorSupplierService.getCandidates(clientId));
	}

	@PostMapping
	ResponseEntity<DebtorSupplierDto> add(@PathVariable String clientId,
	                                      @Valid @RequestBody AddDebtorSupplierDto request) {
		return ResponseEntity.ok(debtorSupplierService.add(clientId, request));
	}

	@DeleteMapping("/{entryId}")
	ResponseEntity<Void> remove(@PathVariable String clientId, @PathVariable String entryId) {
		debtorSupplierService.remove(clientId, entryId);
		return ResponseEntity.ok().build();
	}
}
