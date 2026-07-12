package zw.co.innbucks.online.banking.controller.view.admin;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.online.banking.domain.dto.AuditSearchCriteria;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditCategory;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.util.WebUtil;


import java.time.LocalDate;
import java.util.Arrays;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/admin/audit")
public class AdminAuditController {

	@GetMapping
	public ModelAndView search() {

		var modelView = new ModelAndView("admin/audit/search");

		// The filter dropdowns are built from the enums, so a new audit action appears on the screen
		// without anyone remembering to add it to a list here.
		modelView.addObject("auditActions", Arrays.stream(AuditAction.values()).sorted().toList());
		modelView.addObject("auditCategories", AuditCategory.values());
		modelView.addObject("auditResults", AuditResult.values());

		// The picker starts empty and the server defaults to the last week, so the screen states the cap
		// rather than pre-filling dates that would only pretend to be the user's choice.
		modelView.addObject("maxRangeDays", AuditSearchCriteria.MAX_RANGE_DAYS);

		// Export is a separate permission — a viewer may search without being able to take a copy away.
		modelView.addObject("canExport", WebUtil.hasPermission(SystemPermission.AUDIT_EXPORT.name())
				|| WebUtil.hasPermission("ROLE_ADMIN"));

		return modelView;
	}

	/** Today's activity at a glance. Reached from the search screen — the numbers are the way in. */
	@GetMapping("/dashboard")
	public ModelAndView dashboard() {

		var modelView = new ModelAndView("admin/audit/dashboard");

		// Every figure on this screen counts TODAY, so the links behind them must open the search on
		// TODAY. Without the dates the search falls back to its own default (the last week) and shows a
		// bigger number than the one that was clicked — a drill-down that quietly changes the question.
		modelView.addObject("today", LocalDate.now());

		return modelView;
	}
}
