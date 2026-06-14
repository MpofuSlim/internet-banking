package zw.co.innbucks.online.banking.controller.view.admin;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.online.banking.domain.dto.PermissionDto;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only reference page: the full back office permission catalogue grouped
 * by area. It exists purely for visibility — what each permission means and
 * which area it belongs to — so staff can understand what roles are built from.
 * No editing happens here; roles are composed on {@code /admin/roles}.
 */
@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/admin/permissions")
public class AdminPermissionController {

	@GetMapping
	public ModelAndView index() {

		var groups = new LinkedHashMap<String, List<PermissionDto>>();
		for (SystemPermission permission : SystemPermission.backOfficePermissions()) {
			PermissionDto dto = PermissionDto.builder()
					.name(permission.name())
					.description(permission.getDescription())
					.build();
			dto.setDomain(permission.getDomain());
			groups.computeIfAbsent(permission.getDomain(), key -> new ArrayList<>()).add(dto);
		}

		var modelView = new ModelAndView("admin/permissions");
		modelView.addObject("permissionGroups", groups);
		modelView.addObject("permissionCount", SystemPermission.backOfficePermissions().size());
		return modelView;
	}
}
