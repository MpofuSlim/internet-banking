package zw.co.innbucks.online.banking.service.impl;

import jakarta.transaction.Transactional;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.dto.UpdateClientDetailsDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateInvoiceDiscountingDto;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.repository.ApprovalTierRepository;
import zw.co.innbucks.online.banking.repository.DebtorSupplierRepository;
import zw.co.innbucks.online.banking.repository.ParticipantRepository;
import zw.co.innbucks.online.banking.repository.UserRepository;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingFacilityService;
import zw.co.innbucks.online.banking.service.OverdraftFacilityService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.util.ServiceUtils;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

@Slf4j
@Service
@Transactional
public class ParticipantServiceImpl extends AbstractJpaCrudService<Participant> implements ParticipantService {

	final ParticipantRepository repository;
	final OverdraftFacilityService overdraftFacilityService;
	// Repository (not ApprovalTierService) on purpose: the service would close a constructor
	// cycle — ApprovalTierServiceImpl -> UserService -> ParticipantService.
	final ApprovalTierRepository approvalTierRepository;
	// Repository (not UserService) for the same reason: UserService -> ParticipantService.
	final UserRepository userRepository;
	// Repository (not DebtorSupplierService): that service depends on this one.
	final DebtorSupplierRepository debtorSupplierRepository;
	final InvoiceDiscountingFacilityService facilityService;
	final AuditEventPublisher auditEventPublisher;
	final InvoiceFacilityNotifier facilityNotifier;

	// @Lazy on the overdraft service: it drags in the BankersRealm Feign client, whose creation
	// initialises WebMvc -> WebConfig -> ProfileSwitchService -> back to this service — a cycle
	// that fails the boot. The service is only called inside business methods, never at startup,
	// so a lazy proxy is safe.
	public ParticipantServiceImpl(ParticipantRepository repository,
	                              @Lazy OverdraftFacilityService overdraftFacilityService,
	                              ApprovalTierRepository approvalTierRepository,
	                              UserRepository userRepository,
	                              DebtorSupplierRepository debtorSupplierRepository,
	                              InvoiceDiscountingFacilityService facilityService,
	                              AuditEventPublisher auditEventPublisher,
	                              InvoiceFacilityNotifier facilityNotifier) {

		this.repository = repository;
		this.overdraftFacilityService = overdraftFacilityService;
		this.approvalTierRepository = approvalTierRepository;
		this.userRepository = userRepository;
		this.debtorSupplierRepository = debtorSupplierRepository;
		this.facilityService = facilityService;
		this.auditEventPublisher = auditEventPublisher;
		this.facilityNotifier = facilityNotifier;
	}

	@Override
	public Participant findByIdAndValidate(String participantId) throws ValidationException {

		var participantOptional = get(participantId);

		if (participantOptional.isEmpty()) {
			throw new ValidationException(String.format("Unknown participant id %s", participantId));
		}

		var participant = participantOptional.get();

		if (!participant.isActive()) {
			throw new ValidationException(String.format("Participant with id %s is not active, please contact support",
					participantId));
		}

		return participant;
	}

	@Override
	public long countParticipantsByType(ParticipantType participantType) {

		return repository.countAllByParticipantType(participantType);
	}

	@Override
	@SneakyThrows
	public Participant post(Participant participant) {

		// The inherited back office create endpoint would otherwise persist an individual with no user
		// and no permissions (assignUserRole only knows CORPORATE and BACK_OFFICE) — a profile nobody
		// can log into. Individuals must come through onboarding, which creates the user in the same
		// transaction. Fail loud rather than half-create.
		if (ParticipantType.INDIVIDUAL == participant.getParticipantType()) {
			throw new ValidationException("Onboard individuals via the individual onboarding endpoint");
		}

		validate(participant);
		return super.post(participant);
	}

	@Override
	public Participant createIndividual(Participant participant) {

		return super.post(participant);
	}

	@Override
	public boolean isIndividual(String participantId) {

		return repository.findById(participantId)
				.map(participant -> ParticipantType.INDIVIDUAL == participant.getParticipantType())
				.orElse(false);
	}

	@Override
	public JpaCrudRepository<Participant> getRepository() {

		return repository;
	}

	@Override
	public Participant changeActiveStatus(String participantId, boolean isActive) {

		Participant participant = getParticipant(participantId);
		participant.setActive(isActive);

		return repository.saveAndFlush(participant);

	}

	@Override
	public List<Participant> getParticipants() {

		return repository.findAll();
	}

	@Override
	public List<Participant> getParticipantsByType(ParticipantType type) {

		return repository.findAllByParticipantType(type);
	}

	@Override
	public Page<Participant> getParticipantsByType(ParticipantType type, Pageable pageable) {

		return repository.findAllByParticipantType(type, pageable);
	}

	@Override
	public Page<Participant> getParticipantsByTypeAndName(ParticipantType type, String name, Pageable pageable) {

		return repository.findAllByParticipantTypeAndNameContainingIgnoreCase(type, name, pageable);
	}

	@Override
	@SneakyThrows
	public Participant updateClientDetails(String clientId, UpdateClientDetailsDto request) {

		Participant participant = getParticipant(clientId);

		List<String> changes = new ArrayList<>();

		// Check and track name change
		if (!Objects.equals(participant.getName(), request.getName())) {
			// Validate name uniqueness (excluding current participant)
			Participant existingByName = enforcesUniqueName(participant.getParticipantType())
					? repository.findFirstByNameAndParticipantType(
							request.getName(), participant.getParticipantType())
					: null;
			if (existingByName != null && !existingByName.getId().equals(clientId)) {
				throw new ValidationException(String.format("Participant with name '%s' already exists",
						request.getName()));
			}

			changes.add(String.format("name: '%s' -> '%s'", participant.getName(), request.getName()));
			participant.setName(request.getName());
		}

		// Check and track email change
		if (!Objects.equals(participant.getEmail(), request.getEmail())) {
			changes.add(String.format("email: '%s' -> '%s'", participant.getEmail(), request.getEmail()));
			participant.setEmail(request.getEmail());

			// An individual profile has exactly one login user and one human behind both records, but
			// password-reset links and 2FA codes are sent to the USER's email, not the participant's.
			// Without this sync a corrected email is cosmetic: every security email keeps going to the
			// old address while this screen shows the new one. Corporate users keep their own personal
			// emails, so the sync is individual-only.
			if (ParticipantType.INDIVIDUAL == participant.getParticipantType()) {
				userRepository.findAllByParticipantId(clientId).forEach(user -> {
					changes.add(String.format("user email: '%s' -> '%s'",
							user.getEmail(), request.getEmail()));
					user.setEmail(request.getEmail());
					userRepository.saveAndFlush(user);
				});
			}
		}

		// Check and track authType change
		if (!Objects.equals(participant.getAuthType(), request.getAuthType())) {
			// An individual profile has exactly one user, so there is never a second approver: any auth
			// type above SIMPLE would leave every action stranded in PENDING_AUTHORIZATION forever.
			// "No authorization" is SIMPLE with the transaction confirmation code switched off, not a
			// different auth type.
			if (ParticipantType.INDIVIDUAL == participant.getParticipantType()
					&& AuthType.SIMPLE != request.getAuthType()) {
				throw new ValidationException("Individual profiles always use simple authorization");
			}

			// TIERED with zero tiers configured rejects every subsequent initiation for the
			// client ("Approval tiers not configured") — a one-click payment outage. Force the
			// safe order: configure tiers first, then enable tiered approval.
			if (AuthType.TIERED == request.getAuthType()
					&& !approvalTierRepository.existsByParticipantId(clientId)) {
				throw new ValidationException(
						"Configure approval levels for this client before enabling tiered approval");
			}
			changes.add(String.format("authType: '%s' -> '%s'", participant.getAuthType(), request.getAuthType()));
			participant.setAuthType(request.getAuthType());
		}

		// Check and track twoFactorAuthEnabled change
		if (participant.isTwoFactorAuthEnabled() != request.getTwoFactorAuthEnabled()) {
			changes.add(String.format("twoFactorAuthEnabled: '%s' -> '%s'",
					participant.isTwoFactorAuthEnabled(), request.getTwoFactorAuthEnabled()));
			participant.setTwoFactorAuthEnabled(request.getTwoFactorAuthEnabled());
		}

		// Check and track rtgsStpEnabled change
		if (request.getRtgsStpEnabled() != null && participant.isRtgsStpEnabled() != request.getRtgsStpEnabled()) {
			changes.add(String.format("rtgsStpEnabled: '%s' -> '%s'",
					participant.isRtgsStpEnabled(), request.getRtgsStpEnabled()));
			participant.setRtgsStpEnabled(request.getRtgsStpEnabled());
		}

		// If no changes were made, throw validation exception
		if (changes.isEmpty()) {
			throw new ValidationException("No changes detected");
		}

		log.info("User [{}] updating participant [{}] with changes: {}",
				WebUtil.getUserFullName(), clientId, String.join(", ", changes));

		return repository.saveAndFlush(participant);
	}

	// rollbackOn = Exception: the guards below throw core's CHECKED ValidationException AFTER the setters
	// have changed the managed facility row, and jakarta rolls back only on RuntimeException/Error by
	// default. Without this a refused save COMMITS — e.g. a supplier switched on with no facility account
	// is told "Facility account is required" and is enabled anyway, with no limit at the bank, no audit
	// record and no email. Method-level so the rest of this service keeps its existing semantics.
	@Override
	@SneakyThrows
	@Transactional(rollbackOn = Exception.class)
	public Participant updateInvoiceDiscountingConfig(String clientId, UpdateInvoiceDiscountingDto request) {

		Participant participant = getParticipant(clientId);
		// no row yet = never configured: getOrNew hands back an unsaved all-off facility, persisted below
		// only once a change survives every guard
		var facility = facilityService.getOrNew(participant.getId());
		var termsBefore = InvoiceFacilityNotifier.FacilityTerms.of(facility);

		List<String> changes = new ArrayList<>();

		if (request.getInvoiceDiscountingSupplierEnabled() != null
				&& facility.isSupplierEnabled()
						!= request.getInvoiceDiscountingSupplierEnabled()) {
			changes.add(String.format("invoiceDiscountingSupplierEnabled: '%s' -> '%s'",
					facility.isSupplierEnabled(),
					request.getInvoiceDiscountingSupplierEnabled()));
			facility.setSupplierEnabled(request.getInvoiceDiscountingSupplierEnabled());
		}

		if (request.getInvoiceDiscountingDebtorEnabled() != null
				&& facility.isDebtorEnabled() != request.getInvoiceDiscountingDebtorEnabled()) {
			changes.add(String.format("invoiceDiscountingDebtorEnabled: '%s' -> '%s'",
					facility.isDebtorEnabled(),
					request.getInvoiceDiscountingDebtorEnabled()));
			facility.setDebtorEnabled(request.getInvoiceDiscountingDebtorEnabled());
		}

		var existingSupplierLimit = facility.getSupplierLimit();
		var requestedSupplierLimit = request.getDiscountingSupplierLimit();
		boolean supplierLimitChanged = (existingSupplierLimit == null) != (requestedSupplierLimit == null)
				|| (existingSupplierLimit != null && requestedSupplierLimit != null
						&& existingSupplierLimit.compareTo(requestedSupplierLimit) != 0);
		if (supplierLimitChanged) {
			changes.add(String.format("discountingSupplierLimit: '%s' -> '%s'",
					existingSupplierLimit, requestedSupplierLimit));
			facility.setSupplierLimit(requestedSupplierLimit);
		}

		var existingSupplierExpiry = facility.getSupplierLimitExpiry();
		var requestedSupplierExpiry = request.getDiscountingSupplierLimitExpiry();
		boolean supplierExpiryChanged = (existingSupplierExpiry == null) != (requestedSupplierExpiry == null)
				|| (existingSupplierExpiry != null && !existingSupplierExpiry.equals(requestedSupplierExpiry));
		if (supplierExpiryChanged) {
			changes.add(String.format("discountingSupplierLimitExpiry: '%s' -> '%s'",
					existingSupplierExpiry, requestedSupplierExpiry));
			facility.setSupplierLimitExpiry(requestedSupplierExpiry);
		}

		// Rate changes MUST go through this same diff, not just a setter: an empty `changes` list is
		// rejected as "No changes detected" below, so a rate-only save would be refused outright — and
		// the audit record is built from this list, so a silent setter is also a silent audit gap.
		var existingDiscountRate = facility.getDiscountRate();
		var requestedDiscountRate = request.getDiscountingDiscountRate();
		boolean discountRateChanged = (existingDiscountRate == null) != (requestedDiscountRate == null)
				|| (existingDiscountRate != null && requestedDiscountRate != null
						&& existingDiscountRate.compareTo(requestedDiscountRate) != 0);
		if (discountRateChanged) {
			changes.add(String.format("discountingDiscountRate: '%s' -> '%s'",
					existingDiscountRate, requestedDiscountRate));
			facility.setDiscountRate(requestedDiscountRate);
		}

		var existingFeeRate = facility.getFeeRate();
		var requestedFeeRate = request.getDiscountingFeeRate();
		boolean feeRateChanged = (existingFeeRate == null) != (requestedFeeRate == null)
				|| (existingFeeRate != null && requestedFeeRate != null
						&& existingFeeRate.compareTo(requestedFeeRate) != 0);
		if (feeRateChanged) {
			changes.add(String.format("discountingFeeRate: '%s' -> '%s'",
					existingFeeRate, requestedFeeRate));
			facility.setFeeRate(requestedFeeRate);
		}

		var existingDebtorLimit = facility.getDebtorLimit();
		var requestedDebtorLimit = request.getDiscountingDebtorLimit();
		boolean debtorLimitChanged = (existingDebtorLimit == null) != (requestedDebtorLimit == null)
				|| (existingDebtorLimit != null && requestedDebtorLimit != null
						&& existingDebtorLimit.compareTo(requestedDebtorLimit) != 0);
		if (debtorLimitChanged) {
			changes.add(String.format("discountingDebtorLimit: '%s' -> '%s'",
					existingDebtorLimit, requestedDebtorLimit));
			facility.setDebtorLimit(requestedDebtorLimit);
		}

		var requestedBankClientId = StringUtils.hasText(request.getBankClientId())
				? request.getBankClientId().trim() : null;
		boolean bankClientIdChanged = requestedBankClientId != null
				&& !requestedBankClientId.equals(facility.getBankClientId());
		if (bankClientIdChanged) {
			changes.add(String.format("bankClientId: '%s' -> '%s'",
					facility.getBankClientId(), requestedBankClientId));
			facility.setBankClientId(requestedBankClientId);
		}

		// The facility account rides the same diff as every other field: a setter without a changes.add
		// is a save refused as "No changes detected" AND an audit record without the change in it.
		var requestedFacilityAccount = StringUtils.hasText(request.getBankFacilityAccount())
				? request.getBankFacilityAccount().trim() : null;
		boolean facilityAccountChanged = requestedFacilityAccount != null
				&& !requestedFacilityAccount.equals(facility.getBankFacilityAccount());
		if (facilityAccountChanged) {
			changes.add(String.format("bankFacilityAccount: '%s' -> '%s'",
					facility.getBankFacilityAccount(), requestedFacilityAccount));
			facility.setBankFacilityAccount(requestedFacilityAccount);
		}

		if (changes.isEmpty()) {
			throw new ValidationException("No changes detected");
		}

		// Anchor-led: a corporate is enabled as a supplier only because an anchor has named it on its
		// approved-supplier list (business, Round 3). Enabling one nobody lists would create a facility
		// at the bank for a supplier who can never submit — the picker offers no debtor. Checked on the
		// RESULTING state like the guards below, so a delisted supplier's next config save is refused
		// until an anchor lists it again (disabling it is always allowed).
		if (facility.isSupplierEnabled()
				&& !debtorSupplierRepository.existsBySupplierParticipantId(participant.getId())) {
			throw new ValidationException("This corporate is not on any anchor's approved supplier list"
					+ " — capture it on the anchor's Invoice Discounting tab before enabling it as a supplier");
		}

		// A supplier facility must always carry an expiry: it cascades to the bank limit
		// (p_AddRDLimitClients @ExpiryDate) and caps the invoice due dates a supplier may discount.
		if (facility.isSupplierEnabled()
				&& facility.getSupplierLimitExpiry() == null) {
			throw new ValidationException("Supplier limit expiry is required when enabled as a supplier");
		}

		// A supplier facility must also carry pricing. There is NO global rate fallback any more
		// (UAT round 1, I5/J3 — credit sets the rate when it sets the limit), so a supplier without
		// rates is a supplier whose invoices cannot be priced: the client's pricing panel would simply
		// vanish and the invoice would record no rate at all. Refuse it here rather than let it ship a
		// blank quote. Checked on the RESULTING state, like the expiry guard above — so an already
		// enabled supplier must be given rates on its next config save.
		if (facility.isSupplierEnabled()
				&& (facility.getDiscountRate() == null
						|| facility.getFeeRate() == null)) {
			throw new ValidationException(
					"Discount rate and fee rate are required when enabled as a supplier");
		}

		// A supplier must have its OD (facility) account captured: the disbursement chain raises the
		// application on it and transfers the payout out of it. Sending nothing would let the integration
		// fall back to the settlement account — the self-transfer that has never paid a supplier.
		if (facility.isSupplierEnabled()
				&& !StringUtils.hasText(facility.getBankFacilityAccount())) {
			throw new ValidationException("Facility account is required when enabled as a supplier");
		}

		// BR-first limit sync: the supplier facility lives in BankersRealm, so the bank's books
		// update BEFORE anything persists locally. A BR failure throws and rolls the whole save
		// back — the local limit and the BR facility can never drift.
		// ⚠️ The rate changes are deliberately NOT in this trigger: BR is not sent a rate today (the
		// pricing is OB-side indicative record-and-display, and whether p_AddRDLimitClients even takes
		// one is open question 1.3/2.5 with Dickson). The day it does, `|| discountRateChanged ||
		// feeRateChanged` MUST join this condition, or a rate-only save leaves the two books disagreeing
		// — exactly what BR-first exists to prevent.
		if (facility.isSupplierEnabled()
				&& facility.getSupplierLimit() != null
				&& (supplierLimitChanged || bankClientIdChanged || supplierExpiryChanged
						|| facility.getBankLimitId() == null)) {

			if (!StringUtils.hasText(facility.getBankClientId())) {
				throw new ValidationException("Client ID is required before a supplier limit can be set");
			}

			try {
				var brLimit = overdraftFacilityService.syncSupplierLimit(participant, facility);
				facility.setBankLimitId(brLimit.getLimitId());
				facility.setBankLimitRefNo(brLimit.getLimitRefNo());
				changes.add(String.format("bankLimitId: '%s' (synced to BR)", brLimit.getLimitId()));
			} catch (Exception exception) {
				// FAILURE is written immediately, BEFORE the throw rolls this transaction back —
				// a refused credit-limit change is precisely what the trail must hold.
				auditEventPublisher.publishFailure(AuditAction.INVOICE_DISCOUNTING_CONFIG_CHANGED,
						exception.getMessage(), configChangeDetails(participant, changes));
				throw exception;
			}
		}

		log.info("User [{}] updating invoice discounting config for participant [{}] with changes: {}",
				WebUtil.getUserFullName(), clientId, String.join(", ", changes));

		// Two officers configuring a never-configured client in the same instant would each build a new row;
		// the partial unique index on the live participant refuses the second (idc-schema-indexes.sql).
		facilityService.save(facility);

		// This screen decides who may borrow and how much — every applied change leaves a record. Keyed
		// on the PARTICIPANT, not the facility row, so the client's audit history stays one resource
		// across the move of these fields off the participant.
		auditEventPublisher.publishSuccess(AuditAction.INVOICE_DISCOUNTING_CONFIG_CHANGED,
				"Participant", participant.getId(), configChangeDetails(participant, changes));

		// The client's approvers and the bank read back what was captured — on a single-person screen
		// that read-back is the check on a mis-keyed limit.
		facilityNotifier.facilityChanged(participant, termsBefore, InvoiceFacilityNotifier.FacilityTerms.of(facility));

		return participant;
	}

	private Map<String, Object> configChangeDetails(Participant participant, List<String> changes) {

		Map<String, Object> details = new LinkedHashMap<>();
		details.put("participant", participant.getName());
		details.put("changes", String.join(", ", changes));
		return details;
	}

	@Override
	public List<Participant> getEnabledDebtors() {
		return repository.findEnabledDebtors();
	}

	@Override
	public List<Participant> getEnabledDebtorsForClient(String currentClientId) {
		return repository.findEnabledDebtorsExcluding(currentClientId);
	}

	@Override
	public List<Participant> getEnabledSuppliers() {
		return repository.findEnabledSuppliers();
	}

	@Override
	public Page<Participant> getEnabledSuppliers(String search, Pageable pageable) {
		if (StringUtils.hasText(search)) {
			return repository.searchSuppliers(ServiceUtils.escapeLikeWildcards(search), pageable);
		}
		return repository.findEnabledSuppliers(pageable);
	}

	@Override
	public Page<Participant> getEnabledDebtors(String search, Pageable pageable) {
		if (StringUtils.hasText(search)) {
			return repository.searchDebtors(ServiceUtils.escapeLikeWildcards(search), pageable);
		}
		return repository.findEnabledDebtors(pageable);
	}

	private Participant getParticipant(String participantId) {

		Optional<Participant> participantOptional = repository.findById(participantId);

		if (participantOptional.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND,
					String.format("Failed to locate requested resource with id: %s", participantId));
		}

		return participantOptional.get();
	}

	@SneakyThrows
	private void validate(Participant participant) {

		if (!enforcesUniqueName(participant.getParticipantType())) {
			return;
		}

		Participant existingParticipant = repository.findFirstByNameAndParticipantType(
				participant.getName(), participant.getParticipantType());

		if (existingParticipant != null) {
			throw new ValidationException(String.format("Participant with name: %s already exists",
					participant.getName()));
		}
	}

	/**
	 * A participant's name is a company name for corporates — duplicates there signal a mistake. For an
	 * individual it is a person's name, and two "John Moyo"s are both legitimate customers; enforcing
	 * uniqueness would make the second one impossible to onboard. Individual identity rides the username
	 * (unique) and email instead.
	 */
	private boolean enforcesUniqueName(ParticipantType participantType) {

		return ParticipantType.INDIVIDUAL != participantType;
	}
}
