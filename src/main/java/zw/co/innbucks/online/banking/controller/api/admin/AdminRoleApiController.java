package zw.co.innbucks.online.banking.controller.api.admin;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.online.banking.domain.dto.PermissionDto;
import zw.co.innbucks.online.banking.domain.mapper.PermissionMapper;
import zw.co.innbucks.online.banking.service.PermissionService;

import java.util.List;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/admin/role")
public class AdminRoleApiController {

	protected final PermissionService service;
	protected final PermissionMapper  mapper;

	@GetMapping(value = "/all")
	ResponseEntity<List<PermissionDto>> getRoles() {

		var systemPermissions = service.getSystemPermissions();
		return ResponseEntity.ok(mapper.mapFromDomainList(systemPermissions));
	}

}
