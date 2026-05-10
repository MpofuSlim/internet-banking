package zw.co.innbucks.online.banking.controller.api.backoffice;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.online.banking.domain.dto.ParticipantDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateInvoiceDiscountingDto;
import zw.co.innbucks.online.banking.domain.mapper.ParticipantMapper;
import zw.co.innbucks.online.banking.service.ParticipantService;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/client/{clientId}/invoice-discounting")
public class BackOfficeClientInvoiceDiscountingApiController {

	private final ParticipantService participantService;
	private final ParticipantMapper  participantMapper;

	@PutMapping
	ResponseEntity<ParticipantDto> update(@PathVariable String clientId,
			@Valid @RequestBody UpdateInvoiceDiscountingDto request) {

		var updated = participantService.updateInvoiceDiscountingConfig(clientId, request);
		return ResponseEntity.ok(participantMapper.mapFromDomain(updated));
	}
}
