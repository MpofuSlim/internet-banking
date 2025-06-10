package zw.co.innbucks.online.banking.controller.view.admin;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/admin/roles")
public class RoleController {

	@GetMapping()
	public ModelAndView getBackOfficeUsers() {

		var modelView = new ModelAndView("admin/system-roles");
		return modelView;
	}

}
