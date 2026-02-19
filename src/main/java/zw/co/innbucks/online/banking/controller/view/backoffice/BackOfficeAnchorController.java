package zw.co.innbucks.online.banking.controller.view.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.online.banking.domain.mapper.AnchorMapper;
import zw.co.innbucks.online.banking.service.AnchorService;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/back-office/anchors")
public class BackOfficeAnchorController {

	private final AnchorService service;
	private final AnchorMapper  mapper;

	@GetMapping
	public ModelAndView index() {
		return new ModelAndView("backoffice/invoices/anchors");
	}

	@GetMapping("/{anchorId}")
	public ModelAndView anchorDetails(@PathVariable String anchorId) {

		var anchorOptional = service.get(anchorId);

		if (anchorOptional.isEmpty()) {
			return new ModelAndView("redirect:/back-office/anchors");
		}

		var modelView = new ModelAndView("backoffice/invoices/anchor-details");
		modelView.addObject("anchor", mapper.mapFromDomain(anchorOptional.get()));

		return modelView;
	}
}
