package zw.co.innbucks.online.banking.controller.view.admin;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.online.banking.service.GroupService;
import zw.co.innbucks.online.banking.util.WebUtil;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/admin/departments")
public class AdminDepartmentController {

	protected final GroupService service;

	@GetMapping()
	public ModelAndView getDepartments() {

		var modelView = new ModelAndView("admin/departments");
		modelView.addObject("numberOfDepartments",
				service.getAllForParticipant(WebUtil.getParticipantId()).size());
		return modelView;
	}

}
