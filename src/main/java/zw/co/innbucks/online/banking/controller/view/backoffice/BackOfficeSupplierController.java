package zw.co.innbucks.online.banking.controller.view.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/back-office/suppliers")
public class BackOfficeSupplierController {

	@GetMapping
	public ModelAndView index() {
		return new ModelAndView("backoffice/invoices/suppliers");
	}
}
