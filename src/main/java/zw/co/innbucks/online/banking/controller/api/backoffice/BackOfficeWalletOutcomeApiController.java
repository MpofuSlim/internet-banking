package zw.co.innbucks.online.banking.controller.api.backoffice;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.dto.DataTableDto;
import zw.co.innbucks.core.util.PageUtil;
import zw.co.innbucks.online.banking.domain.dto.HeldWalletTransferDto;
import zw.co.innbucks.online.banking.domain.dto.WalletOutcomeSettleRequest;
import zw.co.innbucks.online.banking.service.TransactionService;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

/**
 * Held payments — bank-to-wallet and wallet-to-bank transfers whose wallet leg (or a wallet-to-bank's bank
 * credit) has no known outcome, and utility payments the provider never confirmed — and the hand settle that
 * closes them.
 *
 * <p>Every endpoint answers to the {@code /api/back-office/transactions/wallet-outcomes/**} →
 * {@code WALLET_OUTCOME_PROCESS} matcher in SecurityConfig — do not add a @PreAuthorize here, the URL
 * matchers are the whole gate. The officer's attestation is enforced by the service, not here.
 */
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/transactions/wallet-outcomes")
public class BackOfficeWalletOutcomeApiController {

	private final TransactionService transactionService;

	@GetMapping
	ResponseEntity<DataTableDto<HeldWalletTransferDto>> getHeldWalletTransfers(
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length) {

		var page = transactionService.getHeldWalletTransfers(PageUtil.toPageable(start, length));

		return ResponseEntity.ok(DataTableDto.<HeldWalletTransferDto>builder()
				.draw(draw)
				.start(start)
				.recordsTotal(page.getTotalElements())
				.recordsFiltered(page.getTotalElements())
				.data(page.getContent())
				.build());
	}

	@GetMapping("/count")
	ResponseEntity<Long> countHeldWalletTransfers() {
		return ResponseEntity.ok(transactionService.countHeldWalletTransfers());
	}

	@PostMapping("/{transactionId}/settle")
	ResponseEntity<HeldWalletTransferDto> settle(@PathVariable String transactionId,
	                                             @Valid @RequestBody WalletOutcomeSettleRequest request) {
		return ResponseEntity.ok(transactionService.settleHeldWalletLegByHand(transactionId, request.getVerdict(),
				request.getReason(), request.isVerified(), request.getExpectedState()));
	}
}
