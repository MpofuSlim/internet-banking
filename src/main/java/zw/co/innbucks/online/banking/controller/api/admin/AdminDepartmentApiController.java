package zw.co.innbucks.online.banking.controller.api.admin;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.dto.DataTableDto;
import zw.co.innbucks.core.util.PageUtil;
import zw.co.innbucks.online.banking.domain.dto.GroupDto;
import zw.co.innbucks.online.banking.domain.mapper.GroupMapper;
import zw.co.innbucks.online.banking.domain.model.Group;
import zw.co.innbucks.online.banking.service.GroupService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.Map;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/admin/department")
public class AdminDepartmentApiController {

	protected final GroupService service;
	protected final GroupMapper  mapper;

	@GetMapping(value = "/paginated")
	ResponseEntity<DataTableDto<GroupDto>> getDepartments(
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length,
			@RequestParam(value = "search", required = false) String search) {

		String participantId = WebUtil.getParticipantId();
		Pageable pageable = PageUtil.toPageable(start, length);

		Page<Group> groupsPage = StringUtils.hasText(search)
				? service.search(participantId, search, pageable)
				: service.getPaged(participantId, pageable);

		var groupDtos = mapper.mapFromDomainList(groupsPage.getContent());
		Map<String, Long> userCounts = service.getUserCountsByGroup();
		groupDtos.forEach(group -> group.setUserCount(userCounts.getOrDefault(group.getId(), 0L)));

		return ResponseEntity.ok(DataTableDto.<GroupDto>builder()
				.draw(draw).start(start)
				.recordsTotal(groupsPage.getTotalElements())
				.recordsFiltered(groupsPage.getTotalElements())
				.data(groupDtos)
				.build());
	}

	@PostMapping
	ResponseEntity<GroupDto> createDepartment(@Valid @RequestBody GroupDto groupDto) {

		var group = mapper.mapToDomain(groupDto);
		// Departments belong to the current (back office) participant — never trust a client value.
		group.setParticipantId(WebUtil.getParticipantId());
		return ResponseEntity.ok(mapper.mapFromDomain(service.create(group)));
	}

	@PutMapping("/{departmentId}")
	ResponseEntity<GroupDto> updateDepartment(@PathVariable String departmentId,
	                                          @Valid @RequestBody GroupDto groupDto) {

		var group = mapper.mapToDomain(groupDto);
		group.setId(departmentId);
		group.setParticipantId(WebUtil.getParticipantId());
		return ResponseEntity.ok(mapper.mapFromDomain(service.update(group)));
	}

	@DeleteMapping("/{departmentId}")
	ResponseEntity<Void> deleteDepartment(@PathVariable String departmentId) {

		service.delete(departmentId, WebUtil.getParticipantId());
		return ResponseEntity.ok().build();
	}
}
