package zw.co.innbucks.online.banking.controller.api.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import zw.co.innbucks.core.util.PageUtil;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.api.AbstractApi;
import zw.co.innbucks.core.dto.DataTableDto;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.online.banking.domain.dto.StatusUpdateDto;
import zw.co.innbucks.online.banking.domain.dto.ParticipantDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateClientDetailsDto;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.enums.Status;
import zw.co.innbucks.online.banking.domain.mapper.ParticipantMapper;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.service.ClientConversionService;
import zw.co.innbucks.online.banking.service.ParticipantService;

import java.util.List;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/client")
public class ClientApiController extends AbstractApi<ParticipantDto, Participant> {

	final ParticipantService        service;
	final ParticipantMapper         mapper;
	final ClientConversionService   conversionService;


	@GetMapping(value = "/{clientType}/all")
	ResponseEntity<List<ParticipantDto>> getClientByType(@PathVariable ParticipantType clientType) {

		var participants = service.getParticipantsByType(clientType);
		return ResponseEntity.ok(mapper.mapFromDomainList(participants));
	}

	@GetMapping(value = "/{clientType}/paginated")
	ResponseEntity<DataTableDto<ParticipantDto>> getClientByTypePaginated(
			@PathVariable ParticipantType clientType,
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length,
			@RequestParam(value = "search", required = false) String search) {

		Pageable pageable = PageUtil.toPageable(start, length);

		Page<Participant> participantsPage;
		if (StringUtils.hasText(search)) {
			participantsPage = service.getParticipantsByTypeAndName(clientType, search, pageable);
		} else {
			participantsPage = service.getParticipantsByType(clientType, pageable);
		}

		DataTableDto<ParticipantDto> dataTable = DataTableDto.<ParticipantDto>builder()
				.draw(draw)
				.start(start)
				.recordsTotal(participantsPage.getTotalElements())
				.recordsFiltered(participantsPage.getTotalElements())
				.data(mapper.mapFromDomainList(participantsPage.getContent()))
				.build();

		return ResponseEntity.ok(dataTable);
	}

	@PutMapping(value = "/{clientId}/details")
	ResponseEntity<ParticipantDto> updateClientDetails(@PathVariable String clientId,
	                                                   @Valid @RequestBody UpdateClientDetailsDto request) {

		var updatedParticipant = service.updateClientDetails(clientId, request);
		return ResponseEntity.ok(mapper.mapFromDomain(updatedParticipant));
	}

	@PutMapping(value = "/status")
	ResponseEntity<String> updateClientStatus(@RequestBody StatusUpdateDto request) {

		service.changeActiveStatus(request.getId(), Status.ACTIVE == request.getStatus());
		return ResponseEntity.ok().build();
	}

	/**
	 * Converts a corporate profile to an individual (retail) profile. Gated on INDIVIDUALS_MANAGE in
	 * SecurityConfig — the permission that governs the individual an operator is turning this client into.
	 */
	@PostMapping(value = "/{clientId}/convert-to-individual")
	ResponseEntity<ParticipantDto> convertToIndividual(@PathVariable String clientId) {

		var participant = conversionService.convertToIndividual(clientId);
		return ResponseEntity.ok(mapper.mapFromDomain(participant));
	}

	@Override
	protected JpaCrudService<Participant> getService() {

		return service;
	}

	@Override
	protected BaseMapper<ParticipantDto, Participant> getMapper() {

		return mapper;
	}
}
