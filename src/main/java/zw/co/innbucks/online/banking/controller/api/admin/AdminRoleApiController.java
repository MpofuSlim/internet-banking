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
import zw.co.innbucks.online.banking.domain.dto.RoleDto;
import zw.co.innbucks.online.banking.domain.mapper.RoleMapper;
import zw.co.innbucks.online.banking.domain.model.Role;
import zw.co.innbucks.online.banking.service.RoleService;

import java.util.List;
import java.util.Map;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/admin/role")
public class AdminRoleApiController {

	protected final RoleService service;
	protected final RoleMapper  mapper;

	@GetMapping(value = "/paginated")
	ResponseEntity<DataTableDto<RoleDto>> getRoles(
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length,
			@RequestParam(value = "search", required = false) String search) {

		Pageable pageable = PageUtil.toPageable(start, length);

		Page<Role> rolesPage = StringUtils.hasText(search)
				? service.search(search, pageable)
				: service.getPaged(pageable);

		var roleDtos = mapper.mapFromDomainList(rolesPage.getContent());
		Map<String, Long> userCounts = service.getUserCountsByRole();
		roleDtos.forEach(role -> role.setUserCount(userCounts.getOrDefault(role.getId(), 0L)));

		return ResponseEntity.ok(DataTableDto.<RoleDto>builder()
				.draw(draw).start(start)
				.recordsTotal(rolesPage.getTotalElements())
				.recordsFiltered(rolesPage.getTotalElements())
				.data(roleDtos)
				.build());
	}

	@PostMapping
	ResponseEntity<RoleDto> createRole(@Valid @RequestBody RoleDto roleDto) {

		var role = mapper.mapToDomain(roleDto);
		role.setPermissions(service.resolvePermissions(roleDto.getPermissions()));
		return ResponseEntity.ok(mapper.mapFromDomain(service.create(role)));
	}

	@PutMapping("/{roleId}")
	ResponseEntity<RoleDto> updateRole(@PathVariable String roleId, @Valid @RequestBody RoleDto roleDto) {

		var role = mapper.mapToDomain(roleDto);
		role.setId(roleId);
		role.setPermissions(service.resolvePermissions(roleDto.getPermissions()));
		return ResponseEntity.ok(mapper.mapFromDomain(service.update(role)));
	}

	@DeleteMapping("/{roleId}")
	ResponseEntity<Void> deleteRole(@PathVariable String roleId) {

		service.delete(roleId);
		return ResponseEntity.ok().build();
	}
}
