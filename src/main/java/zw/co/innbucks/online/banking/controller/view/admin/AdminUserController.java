package zw.co.innbucks.online.banking.controller.view.admin;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import zw.co.innbucks.online.banking.domain.mapper.UserMapper;
import zw.co.innbucks.online.banking.service.GroupService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.RoleService;
import zw.co.innbucks.online.banking.service.impl.UserService;
import zw.co.innbucks.online.banking.util.WebUtil;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/admin/users")
public class AdminUserController {

	protected final UserService        service;
	protected final RoleService        roleService;
	protected final GroupService       groupService;
	protected final ParticipantService participantService;
	protected final UserMapper         mapper;

	@GetMapping()
	public ModelAndView getBackOfficeUsers() {

		var modelView = new ModelAndView("admin/users");
		modelView.addObject("numberOfUsers", service.getNumberOfUsers(WebUtil.getParticipantId()));
		modelView.addObject("allRoles", roleService.getAll());
		return modelView;
	}

	@GetMapping("/{userId}")
	public ModelAndView getBackOfficeUser(@PathVariable String userId, RedirectAttributes redirectAttributes) {

		var modelView = new ModelAndView("admin/user");
		var userOptional = service.get(userId);

		if (userOptional.isEmpty()) {
			redirectAttributes.addFlashAttribute("flashError", "User not found");
			return new ModelAndView("redirect:/admin/users");
		}

		var user = userOptional.get();
		var participant = participantService.get(user.getParticipantId());

		var userRoleIds = user.getRoles() == null ? java.util.Set.<String>of()
				: user.getRoles().stream().map(zw.co.innbucks.core.jpa.AbstractEntity::getId)
						.collect(java.util.stream.Collectors.toSet());

		modelView.addObject("user", mapper.mapFromDomain(user));
		modelView.addObject("participant", participant.orElse(null));
		modelView.addObject("allRoles", roleService.getAll());
		modelView.addObject("userRoleIds", userRoleIds);
		// Department selector data — server-rendered because the core UserDto carries no group.
		// Options are the participant's active departments; userGroupId pre-selects the current one.
		modelView.addObject("allDepartments", groupService.getParticipantGroups(user.getParticipantId()));
		modelView.addObject("userGroupId", user.getGroupId());
		return modelView;
	}

}
