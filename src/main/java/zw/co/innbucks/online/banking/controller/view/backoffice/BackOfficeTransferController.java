package zw.co.innbucks.online.banking.controller.view.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.core.model.BankTranType;
import zw.co.innbucks.online.banking.service.AuthProfileService;
import zw.co.innbucks.online.banking.service.SystemSettingService;

import java.util.Optional;

/**
 * Back Office Transfer View Controller.
 * Handles view rendering for transfer initiation pages in the back office section.
 */
@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/back-office/transfer")
public class BackOfficeTransferController {

	protected final AuthProfileService  authProfileService;
	protected final SystemSettingService systemSettingService;

	@GetMapping("/rtgs")
	public ModelAndView getRtgsTransfer() {

		var modelView = new ModelAndView("backoffice/retail/rtgs-transfer");
		var rtgsBanks = authProfileService.getBanksByTranType(Optional.of(BankTranType.RTGS));
		modelView.addObject("banks", rtgsBanks);
		modelView.addObject("accountBranches", systemSettingService.getAccountBranches());
		return modelView;
	}
}
