package zw.co.innbucks.online.banking.controller;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.online.banking.domain.dto.UserRoleMatrix;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.service.PermissionService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.ArrayList;
import java.util.List;

import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.ROLE_BACK_OFFICE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.ROLE_CLIENT;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getPermissionDisplayText;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(value = "/user/")
public class UserController {

	protected final PermissionService permissionService;

	@GetMapping(value = "profile")
	public ModelAndView index() {

		var userRolesMatrix = new ArrayList<UserRoleMatrix>();
		List<Permission> userEligiblePermissions;

		//get app permissions
		if (WebUtil.hasPermission(String.valueOf(ROLE_CLIENT))) {
			userEligiblePermissions =
					permissionService.getUserEligiblePermissions(String.valueOf(ROLE_CLIENT));

		} else {
			userEligiblePermissions =
					permissionService.getUserEligiblePermissions(String.valueOf(ROLE_BACK_OFFICE));
		}

		userEligiblePermissions.stream().filter(permission -> ROLE_CLIENT != permission.getName()
						&& ROLE_BACK_OFFICE != permission.getName())
				.forEach(permission -> {
					var userRoleMatrix = UserRoleMatrix.builder()
							.name(getPermissionDisplayText(permission.getName()))
							.description(permission.getDescription())
							.assigned(WebUtil.hasPermission(String.valueOf(permission.getName())))
							.build();

					if (SystemPermission.ROLE_CLIENT_VIEW_TRANSACTIONS == permission.getName() &&
							( WebUtil.hasPermission(String.valueOf(ROLE_CLIENT_INITIATE_TRANSACTION)) ||
											WebUtil.hasPermission(String.valueOf(ROLE_CLIENT_APPROVE_TRANSACTION)))){
						userRoleMatrix.setAssigned(true);
					}
					userRolesMatrix.add(userRoleMatrix);
				});

		var modelView = new ModelAndView("user/user-profile");
		modelView.addObject("userRolesMatrix", userRolesMatrix);
		return modelView;
	}

}
