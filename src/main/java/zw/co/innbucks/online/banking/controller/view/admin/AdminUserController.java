package zw.co.innbucks.online.banking.controller.view.admin;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.online.banking.service.impl.UserService;
import zw.co.innbucks.online.banking.util.WebUtil;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/admin/users")
public class AdminUserController {

	protected final UserService service;

	@GetMapping()
	public ModelAndView getBackOfficeUsers() {

		var modelView = new ModelAndView("admin/users");
		modelView.addObject("numberOfUsers", service.getNumberOfUsers(WebUtil.getParticipantId()));
		return modelView;
	}

}
