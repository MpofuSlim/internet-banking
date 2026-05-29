package zw.co.innbucks.online.banking.controller.view.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.mapper.BeneficiaryMapper;
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.online.banking.domain.mapper.ParticipantMapper;
import zw.co.innbucks.online.banking.domain.mapper.StandingOrderMapper;
import zw.co.innbucks.online.banking.domain.mapper.UserMapper;
import zw.co.innbucks.online.banking.repository.ApprovalTierRepository;
import zw.co.innbucks.online.banking.repository.ClientAccountRepository;
import zw.co.innbucks.online.banking.service.BeneficiaryService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.PermissionService;
import zw.co.innbucks.online.banking.service.StandingOrderService;
import zw.co.innbucks.online.banking.service.impl.UserService;

@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/back-office/clients/")
public class BackOfficeClientController {

	protected final     ParticipantService participantService;
	protected final     PermissionService  permissionService;
	protected final     UserService        userService;
	protected final     BeneficiaryService beneficiaryService;
	protected final     StandingOrderService standingOrderService;
	protected final     ParticipantMapper  participantMapper;
	protected final     UserMapper         userMapper;
	protected final     BeneficiaryMapper  beneficiaryMapper;
	protected final     StandingOrderMapper standingOrderMapper;
	protected final     ClientAccountService    clientAccountService;
	protected final     ClientAccountMapper     clientAccountMapper;
	protected final     ClientAccountRepository clientAccountRepository;
	protected final     ApprovalTierRepository  approvalTierRepository;
	public static final String             NUMBER_OF_CORPORATES_TAG = "numberOfCorporates";
	public static final String             NUMBER_OF_INDIVIDUALS_TAG = "numberOfIndividuals";

	@GetMapping(value = "corporates")
	public ModelAndView getCorporates() {

		var modelView = new ModelAndView("backoffice/client/corporates");
		modelView.addObject(NUMBER_OF_CORPORATES_TAG,
				participantService.countParticipantsByType(ParticipantType.CORPORATE));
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

	@GetMapping(value = "corporates/{corporateId}/approval-tiers")
	public ModelAndView getCorporateApprovalTiers(@PathVariable String corporateId) {

		var modelView = new ModelAndView("backoffice/client/corporate-approval-tiers");
		mapClient(corporateId, modelView);
		return modelView;
	}

	@GetMapping(value = "corporates/{corporateId}/users")
	public ModelAndView getCorporateUsers(@PathVariable String corporateId) {

		var modelView = new ModelAndView("backoffice/client/corporate-users");
		mapClient(corporateId, modelView);
		return modelView;
	}

	@GetMapping(value = "corporates/{corporateId}/beneficiaries")
	public ModelAndView getCorporateBeneficiaries(@PathVariable String corporateId) {

		var modelView = new ModelAndView("backoffice/client/corporate-beneficiaries");
		mapClient(corporateId, modelView);
		return modelView;
	}

	@GetMapping(value = "corporates/{corporateId}/beneficiaries/{beneficiaryId}")
	public ModelAndView getCorporateBeneficiary(@PathVariable String corporateId,
	                                            @PathVariable String beneficiaryId,
	                                            RedirectAttributes redirectAttributes) {

		var modelView = new ModelAndView("backoffice/client/corporate-beneficiary-details");
		mapClient(corporateId, modelView);

		var beneficiaryOptional = beneficiaryService.getClientBeneficiary(corporateId, beneficiaryId);
		if (beneficiaryOptional.isEmpty()) {
			redirectAttributes.addFlashAttribute("error", "Beneficiary not found");
			return new ModelAndView("redirect:/back-office/clients/corporates/" + corporateId + "/beneficiaries");
		}

		modelView.addObject("beneficiary", beneficiaryMapper.mapFromDomain(beneficiaryOptional.get()));
		return modelView;
	}

	@GetMapping(value = "corporates/{corporateId}/standing-orders")
	public ModelAndView getCorporateStandingOrders(@PathVariable String corporateId) {

		var modelView = new ModelAndView("backoffice/client/corporate-standing-orders");
		mapClient(corporateId, modelView);
		return modelView;
	}

	@GetMapping(value = "corporates/{corporateId}/standing-orders/{orderId}")
	public ModelAndView getCorporateStandingOrder(@PathVariable String corporateId,
	                                              @PathVariable String orderId,
	                                              RedirectAttributes redirectAttributes) {

		var modelView = new ModelAndView("backoffice/client/corporate-standing-order-details");
		mapClient(corporateId, modelView);

		var orderOptional = standingOrderService.getClientStandingOrder(corporateId, orderId);
		if (orderOptional.isEmpty()) {
			redirectAttributes.addFlashAttribute("error", "Standing order not found");
			return new ModelAndView("redirect:/back-office/clients/corporates/" + corporateId + "/standing-orders");
		}

		var dto = standingOrderMapper.mapFromDomain(orderOptional.get());
		dto.setExecutionSummary(standingOrderService.getExecutionSummary(corporateId, orderId));
		modelView.addObject("standingOrder", dto);
		return modelView;
	}

	@GetMapping(value = "corporates/{corporateId}/details")
	public ModelAndView getCorporateDetails(@PathVariable String corporateId) {

		var modelView = new ModelAndView("backoffice/client/corporate-details");
		mapClient(corporateId, modelView);
		return modelView;
	}

	@GetMapping(value = "corporates/{corporateId}/zimra")
	public ModelAndView getCorporateZimra(@PathVariable String corporateId) {

		var modelView = new ModelAndView("backoffice/client/corporate-zimra");
		mapClient(corporateId, modelView);

		// All non-wallet, non-read-only accounts for registration dropdown
		var allAccounts = clientAccountService.getClientAccounts(corporateId, false)
				.stream()
				.filter(a -> !"WALLET".equalsIgnoreCase(a.getAccountType()))
				.filter(a -> !a.isReadOnlyAccount())
				.toList();
		modelView.addObject("accounts", clientAccountMapper.mapFromDomainList(allAccounts));

		// ZIMRA-registered accounts for display
		var registeredAccounts = clientAccountRepository.findAllByParticipantIdAndZimraTaxAccountTrue(corporateId);
		modelView.addObject("registeredAccounts", clientAccountMapper.mapFromDomainList(registeredAccounts));

		return modelView;
	}

	@GetMapping(value = "corporates/{corporateId}/users/{userId}")
	public ModelAndView getCorporateUser(@PathVariable String corporateId, @PathVariable String userId,
	                                     RedirectAttributes redirectAttributes) {

		var modelView = new ModelAndView("backoffice/client/corporate-user");
		mapClient(corporateId, modelView);

		var userOptional = userService.getClientUser(corporateId, userId);

		if (userOptional.isEmpty()) {
			redirectAttributes.addFlashAttribute("error", "User not found");
			return new ModelAndView("redirect:/back-office/clients/corporates/" + corporateId + "/users");
		}

		var user = userOptional.get();
		var userRolesMatrix = permissionService.getUserRoleMatrix(user.getPermissions());
		modelView.addObject("user", userMapper.mapFromDomain(user));
		modelView.addObject("userRolesMatrix", userRolesMatrix);

		return modelView;
	}

	@GetMapping(value = "individuals")
	public ModelAndView getIndividuals() {

		var modelView = new ModelAndView("backoffice/client/individuals");
		modelView.addObject(NUMBER_OF_INDIVIDUALS_TAG,
				participantService.countParticipantsByType(ParticipantType.INDIVIDUAL));
		return modelView;
	}

	@SneakyThrows
	private void mapClient(String corporateId, ModelAndView modelView) {

		var clientOptional = participantService.get(corporateId);

		if (clientOptional.isEmpty()) {
			throw new ValidationException(String.format("Unknown corporate id %s", corporateId));
		}

		modelView.addObject("client", participantMapper.mapFromDomain(clientOptional.get()));
		// Drives the conditional nav link to the Approval Tiers tab — shown when the client
		// is on TIERED auth type or already has any tier rows (so admins can still get back
		// to the page after flipping auth type away).
		modelView.addObject("clientHasApprovalTiers",
				approvalTierRepository.findAllByParticipantIdOrderByTierLevelAsc(corporateId).size() > 0);
	}

}
