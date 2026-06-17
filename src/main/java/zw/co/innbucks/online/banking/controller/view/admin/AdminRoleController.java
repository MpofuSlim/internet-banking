package zw.co.innbucks.online.banking.controller.view.admin;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.online.banking.service.RoleService;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/admin/roles")
public class AdminRoleController {

	protected final RoleService service;

	@GetMapping()
	public ModelAndView getBackOfficeUsers() {

		var modelView = new ModelAndView("admin/roles");
		modelView.addObject("numberOfRoles", service.getAll().size());
		return modelView;
	}

}
