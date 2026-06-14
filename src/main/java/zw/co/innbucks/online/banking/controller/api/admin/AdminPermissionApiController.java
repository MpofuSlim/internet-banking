package zw.co.innbucks.online.banking.controller.api.admin;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.online.banking.domain.dto.PermissionDto;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;

import java.util.List;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/admin/permission")
public class AdminPermissionApiController {

	/**
	 * The assignable back office permission catalog, straight from the enum —
	 * the role matrix groups rows by {@code domain} client-side.
	 */
	@GetMapping(value = "/all")
	ResponseEntity<List<PermissionDto>> getBackOfficePermissions() {

		List<PermissionDto> catalog = SystemPermission.backOfficePermissions().stream()
				.map(permission -> {
					PermissionDto dto = PermissionDto.builder()
							.name(permission.name())
							.description(permission.getDescription())
							.build();
					dto.setDomain(permission.getDomain());
					return dto;
				})
				.toList();
		return ResponseEntity.ok(catalog);
	}
}
