package zw.co.innbucks.online.banking.controller.api.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import zw.co.innbucks.core.util.PageUtil;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;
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
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.StatusUpdateDto;
import zw.co.innbucks.online.banking.domain.dto.ParticipantDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateClientDetailsDto;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.mapper.ParticipantMapper;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.service.BackOfficeChangeRequestService;
import zw.co.innbucks.online.banking.service.ClientConversionService;
import zw.co.innbucks.online.banking.service.ParticipantService;

import java.util.List;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/client")
public class ClientApiController extends AbstractApi<ParticipantDto, Participant> {

	final ParticipantService             service;
	final ParticipantMapper              mapper;
	final ClientConversionService        conversionService;
	final BackOfficeChangeRequestService changeRequestService;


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

	/**
	 * Captures a change to the client's profile for approval. Changing a client's authorisation type
	 * or notification address decides how — and to whom — that company's money can be released, so it
	 * waits for a second officer; the change request service applies it immediately if dual control is
	 * switched off.
	 */
	@PutMapping(value = "/{clientId}/details")
	ResponseEntity<ActionResponseDto> updateClientDetails(@PathVariable String clientId,
	                                                      @Valid @RequestBody UpdateClientDetailsDto request)
			throws ValidationException {

		return ResponseEntity.ok(changeRequestService.submit(BackOfficeOperation.UPDATE_CLIENT_DETAILS,
				clientId, clientId, request.getName(), request));
	}

	@PutMapping(value = "/status")
	ResponseEntity<ActionResponseDto> updateClientStatus(@Valid @RequestBody StatusUpdateDto request)
			throws ValidationException {

		return ResponseEntity.ok(changeRequestService.submit(BackOfficeOperation.CHANGE_CLIENT_STATUS,
				request.getId(), request.getId(), String.valueOf(request.getStatus()), request));
	}

	/**
	 * Converts a corporate profile to an individual (retail) profile. Gated on INDIVIDUALS_MANAGE in
	 * SecurityConfig — the permission that governs the individual an operator is turning this client into.
	 */
	@PostMapping(value = "/{clientId}/convert-to-individual")
	ResponseEntity<ActionResponseDto> convertToIndividual(@PathVariable String clientId)
			throws ValidationException {

		return ResponseEntity.ok(changeRequestService.submit(BackOfficeOperation.CONVERT_TO_INDIVIDUAL,
				clientId, clientId, null, null));
	}

	// The generic create/update/delete inherited from the base API operate on the RAW entity with no
	// scoping and no validation of any kind — a PUT could rewrite a client's authorisation type, and a
	// DELETE could soft-delete a whole company, both without passing the checks the endpoints above
	// apply and without leaving a change request behind. Disable them so every client mutation goes
	// through the scoped, dual-controlled paths; post() stays open, since creating an empty client
	// record issues no credentials and grants nobody anything.
	@Override
	public ResponseEntity<ParticipantDto> put(@PathVariable("id") String id,
	                                          @Valid @RequestBody ParticipantDto api) {
		throw new ResponseStatusException(HttpStatus.METHOD_NOT_ALLOWED, "Operation not supported");
	}

	@Override
	public void delete(@PathVariable("id") String id) {
		log.warn("Generic delete called for raw client id: {}. Not supported.", id);
		throw new ResponseStatusException(HttpStatus.METHOD_NOT_ALLOWED, "Operation not supported");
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
