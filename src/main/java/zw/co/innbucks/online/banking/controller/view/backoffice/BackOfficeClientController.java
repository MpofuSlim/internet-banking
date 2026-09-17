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
import zw.co.innbucks.online.banking.repository.ClientAccountRepository;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.service.BeneficiaryService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.DebtorSupplierService;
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
	protected final     ClientFeatureService    clientFeatureService;
	protected final     ClientAccountMapper     clientAccountMapper;
	protected final     ClientAccountRepository clientAccountRepository;
	protected final     DebtorSupplierService   debtorSupplierService;
	public static final String             NUMBER_OF_CORPORATES_TAG = "numberOfCorporates";
	public static final String             NUMBER_OF_INDIVIDUALS_TAG = "numberOfIndividuals";

	// Beneficiaries and standing orders are the SAME screens for both client types — one template each,
	// picking its header via fragments/client-header. Only the row/back link differs, so the base path is
	// handed to the view rather than hard-coded in the shared JS.
	private static final String CORPORATE_BASE_PATH  = "/back-office/clients/corporates";
	private static final String INDIVIDUAL_BASE_PATH = "/back-office/clients/individuals";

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

		var modelView = new ModelAndView("backoffice/client/client-beneficiaries");
		mapClient(corporateId, modelView);
		return beneficiariesView(modelView, CORPORATE_BASE_PATH);
	}

	@GetMapping(value = "corporates/{corporateId}/beneficiaries/{beneficiaryId}")
	public ModelAndView getCorporateBeneficiary(@PathVariable String corporateId,
	                                            @PathVariable String beneficiaryId,
	                                            RedirectAttributes redirectAttributes) {

		var modelView = new ModelAndView("backoffice/client/client-beneficiary-details");
		mapClient(corporateId, modelView);
		return beneficiaryView(modelView, corporateId, beneficiaryId, CORPORATE_BASE_PATH, redirectAttributes);
	}

	@GetMapping(value = "corporates/{corporateId}/standing-orders")
	public ModelAndView getCorporateStandingOrders(@PathVariable String corporateId) {

		var modelView = new ModelAndView("backoffice/client/client-standing-orders");
		mapClient(corporateId, modelView);
		return standingOrdersView(modelView, CORPORATE_BASE_PATH);
	}

	@GetMapping(value = "corporates/{corporateId}/standing-orders/{orderId}")
	public ModelAndView getCorporateStandingOrder(@PathVariable String corporateId,
	                                              @PathVariable String orderId,
	                                              RedirectAttributes redirectAttributes) {

		var modelView = new ModelAndView("backoffice/client/client-standing-order-details");
		mapClient(corporateId, modelView);
		return standingOrderView(modelView, corporateId, orderId, CORPORATE_BASE_PATH, redirectAttributes);
	}

	@GetMapping(value = "corporates/{corporateId}/details")
	public ModelAndView getCorporateDetails(@PathVariable String corporateId) {

		var modelView = new ModelAndView("backoffice/client/corporate-details");
		mapClient(corporateId, modelView);
		return modelView;
	}

	@GetMapping(value = "corporates/{corporateId}/invoice-discounting")
	public ModelAndView getCorporateInvoiceDiscounting(@PathVariable String corporateId) {

		var modelView = new ModelAndView("backoffice/client/corporate-invoice-discounting");
		mapClient(corporateId, modelView);

		// The rates each anchor suggested for THIS corporate as a supplier. The form pre-fills its own
		// rate fields from the first one only while the supplier has no rates of its own, and names the
		// anchor beside the field so credit knows the figure is a suggestion, not a saved price.
		modelView.addObject("listingDebtors", debtorSupplierService.getListingDebtorNames(corporateId));
		modelView.addObject("supplierRateSuggestions", debtorSupplierService.getRateSuggestions(corporateId));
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
			redirectAttributes.addFlashAttribute("flashError", "User not found");
			return new ModelAndView("redirect:/back-office/clients/corporates/" + corporateId + "/users");
		}

		var user = userOptional.get();
		var userRolesMatrix = permissionService.getUserRoleMatrix(user.getPermissions());
		modelView.addObject("user", userMapper.mapFromDomain(user));
		modelView.addObject("userRolesMatrix", userRolesMatrix);

		// Gates the Profile Access card server-side, so the feature being off means the card never renders —
		// rather than rendering and then vanishing when its first API call comes back 403. Resolved on the
		// corporate being managed: multi-profile is a client feature keyed on this client's type.
		modelView.addObject("multiProfileAccessEnabled",
				clientFeatureService.isEnabled(ClientFeature.MULTI_PROFILE_ACCESS, corporateId));

		return modelView;
	}

	@GetMapping(value = "individuals")
	public ModelAndView getIndividuals() {

		var modelView = new ModelAndView("backoffice/client/individuals");
		modelView.addObject(NUMBER_OF_INDIVIDUALS_TAG,
				participantService.countParticipantsByType(ParticipantType.INDIVIDUAL));
		return modelView;
	}

	/** The individual's landing tab: linked accounts, same as the corporate landing. */
	@GetMapping(value = {"individuals/{individualId}", "individuals/{individualId}/accounts"})
	public ModelAndView getIndividual(@PathVariable String individualId) {

		var modelView = new ModelAndView("backoffice/client/individual-overview");
		mapIndividual(individualId, modelView);
		return modelView;
	}

	/**
	 * Profile, the single login user, and any feature exceptions. An individual has no Users tab (there
	 * is exactly one user, shown inline here), no Approval Levels (nobody to approve against) and no
	 * ZIMRA registration (a corporate-tax flow).
	 */
	@GetMapping(value = "individuals/{individualId}/details")
	public ModelAndView getIndividualDetails(@PathVariable String individualId) {

		var modelView = new ModelAndView("backoffice/client/individual-details");
		mapIndividual(individualId, modelView);

		// Exactly one user by construction, but tolerate a profile whose user creation failed rather than
		// blowing up the page — the card renders an empty state and back office can see something is wrong.
		userService.getClientUsers(individualId).stream().findFirst()
				.ifPresent(user -> {
					modelView.addObject("user", userMapper.mapFromDomain(user));
					// The Profile Access card grants this person access to companies. It is keyed on the
					// USER, and an individual has no user page of its own, so the matrix the grant/edit
					// modals need is resolved here.
					modelView.addObject("userRolesMatrix",
							permissionService.getUserRoleMatrix(user.getPermissions()));
				});

		// Gates the Profile Access card server-side, so the feature being off means the card never renders —
		// rather than rendering and then vanishing when its first API call comes back 403. Resolved on the
		// individual being managed: multi-profile is a client feature keyed on this client's type, so an
		// individual can be granted company access even where the corporate rule is off (and vice versa).
		modelView.addObject("multiProfileAccessEnabled",
				clientFeatureService.isEnabled(ClientFeature.MULTI_PROFILE_ACCESS, individualId));

		return modelView;
	}

	@GetMapping(value = "individuals/{individualId}/beneficiaries")
	public ModelAndView getIndividualBeneficiaries(@PathVariable String individualId) {

		var modelView = new ModelAndView("backoffice/client/client-beneficiaries");
		mapIndividual(individualId, modelView);
		return beneficiariesView(modelView, INDIVIDUAL_BASE_PATH);
	}

	@GetMapping(value = "individuals/{individualId}/beneficiaries/{beneficiaryId}")
	public ModelAndView getIndividualBeneficiary(@PathVariable String individualId,
	                                             @PathVariable String beneficiaryId,
	                                             RedirectAttributes redirectAttributes) {

		var modelView = new ModelAndView("backoffice/client/client-beneficiary-details");
		mapIndividual(individualId, modelView);
		return beneficiaryView(modelView, individualId, beneficiaryId, INDIVIDUAL_BASE_PATH, redirectAttributes);
	}

	/**
	 * Individuals default to the standing-orders feature ON, so back office must be able to see and stop an
	 * order here — an order outlives the profile unless someone cancels it.
	 */
	@GetMapping(value = "individuals/{individualId}/standing-orders")
	public ModelAndView getIndividualStandingOrders(@PathVariable String individualId) {

		var modelView = new ModelAndView("backoffice/client/client-standing-orders");
		mapIndividual(individualId, modelView);
		return standingOrdersView(modelView, INDIVIDUAL_BASE_PATH);
	}

	@GetMapping(value = "individuals/{individualId}/standing-orders/{orderId}")
	public ModelAndView getIndividualStandingOrder(@PathVariable String individualId,
	                                               @PathVariable String orderId,
	                                               RedirectAttributes redirectAttributes) {

		var modelView = new ModelAndView("backoffice/client/client-standing-order-details");
		mapIndividual(individualId, modelView);
		return standingOrderView(modelView, individualId, orderId, INDIVIDUAL_BASE_PATH, redirectAttributes);
	}

	private ModelAndView beneficiariesView(ModelAndView modelView, String basePath) {

		modelView.addObject("clientBasePath", basePath);
		return modelView;
	}

	private ModelAndView standingOrdersView(ModelAndView modelView, String basePath) {

		modelView.addObject("clientBasePath", basePath);
		return modelView;
	}

	/** Shared by both client types — the beneficiary lookup is already scoped by clientId. */
	private ModelAndView beneficiaryView(ModelAndView modelView, String clientId, String beneficiaryId,
	                                     String basePath, RedirectAttributes redirectAttributes) {

		modelView.addObject("clientBasePath", basePath);

		var beneficiaryOptional = beneficiaryService.getClientBeneficiary(clientId, beneficiaryId);
		if (beneficiaryOptional.isEmpty()) {
			redirectAttributes.addFlashAttribute("flashError", "Beneficiary not found");
			return new ModelAndView("redirect:" + basePath + "/" + clientId + "/beneficiaries");
		}

		modelView.addObject("beneficiary", beneficiaryMapper.mapFromDomain(beneficiaryOptional.get()));
		return modelView;
	}

	/** Shared by both client types — the order lookup is already scoped by clientId. */
	private ModelAndView standingOrderView(ModelAndView modelView, String clientId, String orderId,
	                                       String basePath, RedirectAttributes redirectAttributes) {

		modelView.addObject("clientBasePath", basePath);

		var orderOptional = standingOrderService.getClientStandingOrder(clientId, orderId);
		if (orderOptional.isEmpty()) {
			redirectAttributes.addFlashAttribute("flashError", "Standing order not found");
			return new ModelAndView("redirect:" + basePath + "/" + clientId + "/standing-orders");
		}

		var dto = standingOrderMapper.mapFromDomain(orderOptional.get());
		dto.setExecutionSummary(standingOrderService.getExecutionSummary(clientId, orderId));
		modelView.addObject("standingOrder", dto);
		return modelView;
	}

	@SneakyThrows
	private void mapClient(String corporateId, ModelAndView modelView) {

		var clientOptional = participantService.get(corporateId);

		if (clientOptional.isEmpty()) {
			throw new ValidationException(String.format("Unknown corporate id %s", corporateId));
		}

		modelView.addObject("client", participantMapper.mapFromDomain(clientOptional.get()));
	}

	/**
	 * As {@link #mapClient} but refuses a corporate id. The individual pages hide the corporate-only
	 * surface (users, approval levels, ZIMRA) and lock the auth type to simple — serving a corporate
	 * through them would quietly present it as something it is not.
	 */
	@SneakyThrows
	private void mapIndividual(String individualId, ModelAndView modelView) {

		var client = participantService.get(individualId)
				.filter(participant -> ParticipantType.INDIVIDUAL == participant.getParticipantType())
				.orElseThrow(() -> new ValidationException(
						String.format("Unknown individual id %s", individualId)));

		modelView.addObject("client", participantMapper.mapFromDomain(client));
	}

}
