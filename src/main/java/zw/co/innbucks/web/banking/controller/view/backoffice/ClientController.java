package zw.co.innbucks.web.banking.controller.view.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.web.banking.domain.mapper.ParticipantMapper;
import zw.co.innbucks.web.banking.service.ParticipantService;

import static zw.co.innbucks.web.banking.domain.enums.ParticipantType.CORPORATE;
import static zw.co.innbucks.web.banking.domain.enums.ParticipantType.INDIVIDUAL;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/back-office/clients/")
public class ClientController {

	final               ParticipantService service;
	final               ParticipantMapper  mapper;
	public static final String             NUMBER_OF_CORPORATES_TAG  = "numberOfCorporates";
	public static final String             NUMBER_OF_INDIVIDUALS_TAG = "numberOfIndividuals";

	@GetMapping(value = "corporates")
	public ModelAndView getCorporates() {

		var modelView = new ModelAndView("backoffice/client/corporates");
		modelView.addObject(NUMBER_OF_CORPORATES_TAG, service.countParticipantsByType(CORPORATE));
		return modelView;
	}

	@GetMapping(value = {"corporates/{corporateId}", "corporates/{corporateId}/accounts"})
	public ModelAndView getCorporate(@PathVariable String corporateId) {


		var modelView = new ModelAndView("backoffice/client/corporate-overview");
		mapClient(corporateId, modelView);
		return modelView;
	}

	@GetMapping(value = "corporates/{corporateId}/transactions")
	public ModelAndView getCorporateTransactions(@PathVariable String corporateId) {

		var modelView = new ModelAndView("backoffice/client/corporate-transactions");
		mapClient(corporateId, modelView);
		return modelView;
	}

	@GetMapping(value = "corporates/{corporateId}/authorizations")
	public ModelAndView getCorporateAuthorizations(@PathVariable String corporateId) {

		var modelView = new ModelAndView("backoffice/client/corporate-authorizations");
		mapClient(corporateId, modelView);
		return modelView;
	}

	@GetMapping(value = "corporates/{corporateId}/users")
	public ModelAndView getCorporateUsers(@PathVariable String corporateId) {

		var modelView = new ModelAndView("backoffice/client/corporate-users");
		mapClient(corporateId, modelView);
		return modelView;
	}

	@GetMapping(value = "individuals")
	public ModelAndView getIndividuals() {

		var modelView = new ModelAndView("backoffice/client/individuals");
		modelView.addObject(NUMBER_OF_INDIVIDUALS_TAG, service.countParticipantsByType(INDIVIDUAL));
		return modelView;
	}

	@SneakyThrows
	private void mapClient(String corporateId, ModelAndView modelView) {

		var clientOptional = service.findById(corporateId);

		if (clientOptional.isEmpty()) {
			throw new ValidationException(String.format("Unknown corporate id %s", corporateId));
		}

		modelView.addObject("client", mapper.mapFromDomain(clientOptional.get()));
	}

}
