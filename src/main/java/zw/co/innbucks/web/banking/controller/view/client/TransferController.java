package zw.co.innbucks.web.banking.controller.view.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.web.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.web.banking.service.ClientAccountService;
import zw.co.innbucks.web.banking.util.WebUtil;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/transfer/")
public class TransferController {

	protected final ClientAccountService accountService;
	protected final ClientAccountMapper  accountMapper;

	@GetMapping(value = "internal")
	public ModelAndView getInternalTransfer() {

		return getModelView("Internal");
	}

	@GetMapping(value = "rtgs")
	public ModelAndView getRtgsTransfer() {

		return getModelView("RTGS");
	}

	@GetMapping(value = "own")
	public ModelAndView getOwnTransfer() {

		return getModelView("Own Account");
	}

	@GetMapping(value = "zipit")
	public ModelAndView getZipitTransfer() {

		return getModelView("ZIPIT");
	}

	@GetMapping(value = "telegraphic")
	public ModelAndView getTelegraphicTransfer() {

		return getModelView("Telegraphic");
	}

	private ModelAndView getModelView(String transferType) {

		var modelView = new ModelAndView("client/transfer");
		modelView.addObject("transferType", transferType);
		var accounts = accountService.getClientAccounts(WebUtil.getParticipantId());
		modelView.addObject("accounts", accountMapper.mapFromDomainList(accounts));
		modelView.addObject("clientId", WebUtil.getParticipantId());
		return modelView;
	}
}
