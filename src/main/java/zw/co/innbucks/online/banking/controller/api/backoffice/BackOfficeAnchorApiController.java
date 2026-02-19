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
import zw.co.innbucks.online.banking.domain.dto.AnchorDto;
import zw.co.innbucks.online.banking.domain.dto.ParticipantDto;
import zw.co.innbucks.online.banking.domain.mapper.AnchorMapper;
import zw.co.innbucks.online.banking.domain.mapper.ParticipantMapper;
import zw.co.innbucks.online.banking.service.AnchorService;

import java.util.List;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/anchors")
public class BackOfficeAnchorApiController {

	private final AnchorService     service;
	private final AnchorMapper      mapper;
	private final ParticipantMapper participantMapper;

	@GetMapping
	ResponseEntity<List<AnchorDto>> getAllAnchors(
			@RequestParam(value = "status", required = false) String status) {

		var anchors = (status != null && status.equalsIgnoreCase("ACTIVE"))
				? service.getActiveAnchors()
				: service.getAllAnchors();

		return ResponseEntity.ok(mapper.mapFromDomainList(anchors));
	}

	@SneakyThrows
	@GetMapping("/{anchorId}")
	ResponseEntity<AnchorDto> getAnchor(@PathVariable String anchorId) {

		var anchor = service.get(anchorId)
				.orElseThrow(() -> new ResourceNotFoundException("Anchor not found"));

		return ResponseEntity.ok(mapper.mapFromDomain(anchor));
	}

	@PostMapping
	ResponseEntity<AnchorDto> createAnchor(@Valid @RequestBody AnchorDto dto) {

		var anchor = service.createFromCorporate(dto.getParticipantId(), dto.getNotes());
		return ResponseEntity.ok(mapper.mapFromDomain(anchor));
	}

	@SneakyThrows
	@PutMapping("/{anchorId}")
	ResponseEntity<AnchorDto> updateAnchor(@PathVariable String anchorId, @RequestBody AnchorDto dto) {

		var anchor = service.updateAnchor(anchorId, dto.getNotes(),
				dto.getContactEmail(), dto.getContactPhone(), dto.getAddress());

		return ResponseEntity.ok(mapper.mapFromDomain(anchor));
	}

	@PostMapping("/{anchorId}/activate")
	ResponseEntity<AnchorDto> activate(@PathVariable String anchorId) {

		var anchor = service.activate(anchorId);
		return ResponseEntity.ok(mapper.mapFromDomain(anchor));
	}

	@PostMapping("/{anchorId}/deactivate")
	ResponseEntity<AnchorDto> deactivate(@PathVariable String anchorId) {

		var anchor = service.deactivate(anchorId);
		return ResponseEntity.ok(mapper.mapFromDomain(anchor));
	}

	@GetMapping("/corporates")
	ResponseEntity<List<ParticipantDto>> getAvailableCorporates() {

		var corporates = service.getAvailableCorporates();
		return ResponseEntity.ok(participantMapper.mapFromDomainList(corporates));
	}
}
