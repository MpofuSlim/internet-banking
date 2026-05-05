package zw.co.innbucks.online.banking.controller.api.backoffice;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.exception.ResourceNotFoundException;
import zw.co.innbucks.online.banking.domain.dto.DebtorDto;
import zw.co.innbucks.online.banking.domain.dto.ParticipantDto;
import zw.co.innbucks.online.banking.domain.mapper.DebtorMapper;
import zw.co.innbucks.online.banking.domain.mapper.ParticipantMapper;
import zw.co.innbucks.online.banking.service.DebtorService;

import java.util.List;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/debtors")
public class BackOfficeDebtorApiController {

	private final DebtorService     service;
	private final DebtorMapper      mapper;
	private final ParticipantMapper participantMapper;

	@GetMapping
	ResponseEntity<List<DebtorDto>> getAllDebtors(
			@RequestParam(value = "status", required = false) String status) {

		var debtors = (status != null && status.equalsIgnoreCase("ACTIVE"))
				? service.getActiveDebtors()
				: service.getAllDebtors();

		return ResponseEntity.ok(mapper.mapFromDomainList(debtors));
	}

	@SneakyThrows
	@GetMapping("/{debtorId}")
	ResponseEntity<DebtorDto> getDebtor(@PathVariable String debtorId) {

		var debtor = service.get(debtorId)
				.orElseThrow(() -> new ResourceNotFoundException("Debtor not found"));

		return ResponseEntity.ok(mapper.mapFromDomain(debtor));
	}

	@PostMapping
	ResponseEntity<DebtorDto> createDebtor(@Valid @RequestBody DebtorDto dto) {

		var debtor = service.createFromCorporate(dto.getParticipantId(), dto.getNotes());
		return ResponseEntity.ok(mapper.mapFromDomain(debtor));
	}

	@SneakyThrows
	@PutMapping("/{debtorId}")
	ResponseEntity<DebtorDto> updateDebtor(@PathVariable String debtorId, @RequestBody DebtorDto dto) {

		var debtor = service.updateDebtor(debtorId, dto.getNotes());
		return ResponseEntity.ok(mapper.mapFromDomain(debtor));
	}

	@PostMapping("/{debtorId}/activate")
	ResponseEntity<DebtorDto> activate(@PathVariable String debtorId) {

		var debtor = service.activate(debtorId);
		return ResponseEntity.ok(mapper.mapFromDomain(debtor));
	}

	@PostMapping("/{debtorId}/deactivate")
	ResponseEntity<DebtorDto> deactivate(@PathVariable String debtorId) {

		var debtor = service.deactivate(debtorId);
		return ResponseEntity.ok(mapper.mapFromDomain(debtor));
	}

	@GetMapping("/corporates")
	ResponseEntity<List<ParticipantDto>> getAvailableCorporates() {

		var corporates = service.getAvailableCorporates();
		return ResponseEntity.ok(participantMapper.mapFromDomainList(corporates));
	}
}
