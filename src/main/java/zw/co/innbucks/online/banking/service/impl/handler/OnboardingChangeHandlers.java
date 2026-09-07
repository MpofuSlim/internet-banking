package zw.co.innbucks.online.banking.service.impl.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import zw.co.innbucks.core.dto.UserDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.ClientAccountDto;
import zw.co.innbucks.online.banking.domain.dto.IndividualOnboardingDto;
import zw.co.innbucks.online.banking.domain.dto.SaveApprovalTiersRequest;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.model.ApprovalTier;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.online.banking.domain.mapper.UserMapper;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;
import zw.co.innbucks.online.banking.service.ApprovalTierService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.IndividualOnboardingService;
import zw.co.innbucks.online.banking.service.impl.UserService;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The four onboarding handlers — what happens once a checker approves a captured onboarding step.
 *
 * <p>Grouped in one file because each is four lines of delegation to the service the back office
 * screen already used; splitting them across four files would bury the one thing worth reading,
 * which is that none of them does anything the direct call did not.
 *
 * <p>Creating a user and creating an individual profile are where login credentials are emailed
 * (both run through {@code UserService.post}). That is the entire point of the gate: the maker's
 * capture sends nothing, and the credentials go out here, after a second officer has approved.
 */
@Slf4j
public final class OnboardingChangeHandlers {

	private OnboardingChangeHandlers() {

	}

	@Component
	static class CreateCorporateUser extends AbstractBackOfficeChangeHandler {

		private final UserService          userService;
		private final UserMapper           userMapper;
		private final PendingUsernameGuard pendingUsernames;

		CreateCorporateUser(ObjectMapper objectMapper, UserService userService, UserMapper userMapper,
		                    PendingUsernameGuard pendingUsernames) {

			super(objectMapper);
			this.userService = userService;
			this.userMapper = userMapper;
			this.pendingUsernames = pendingUsernames;
		}

		@Override
		public BackOfficeOperation operation() {

			return BackOfficeOperation.CREATE_CORPORATE_USER;
		}

		@Override
		public void validate(BackOfficeChangeRequest request) throws ValidationException {

			// Checked at capture so the maker learns NOW, not after a checker approved a username
			// somebody else has since taken. It is re-checked on the real create, which is the
			// authority — this is only the fail-fast half.
			var dto = payload(request, UserDto.class);
			var username = dto.getCredential() == null ? null : dto.getCredential().getUsername();
			if (username != null && !userService.isUsernameAvailable(username)) {
				throw new ValidationException(String.format("The username %s is already taken", username));
			}
			// ...and not already on its way in through another pending capture, or the checker approves
			// a request that can only ever fail at apply time.
			pendingUsernames.requireNotPending(username);
		}

		@Override
		public String execute(BackOfficeChangeRequest request) {

			var dto = payload(request, UserDto.class);
			// The target client comes off the REQUEST, never the payload: the capture endpoint took it
			// from the URL it was authorised on, so a payload edited in flight cannot redirect a new
			// user into a different company.
			dto.setParticipantId(requireClientId(request));
			return userService.post(userMapper.mapToDomain(dto)).getId();
		}
	}

	@Component
	static class LinkClientAccount extends AbstractBackOfficeChangeHandler {

		private final ClientAccountService clientAccountService;
		private final ClientAccountMapper  clientAccountMapper;

		LinkClientAccount(ObjectMapper objectMapper, ClientAccountService clientAccountService,
		                  ClientAccountMapper clientAccountMapper) {

			super(objectMapper);
			this.clientAccountService = clientAccountService;
			this.clientAccountMapper = clientAccountMapper;
		}

		@Override
		public BackOfficeOperation operation() {

			return BackOfficeOperation.LINK_CLIENT_ACCOUNT;
		}

		/**
		 * A link that already exists is refused at capture. The real create refuses it too, but only
		 * after a checker has spent an approval on it — and because a link carries no target id there is
		 * no one-in-flight guard to stop the same account being captured twice over.
		 */
		@Override
		public void validate(BackOfficeChangeRequest request) throws ValidationException {

			var accountNumber = payload(request, ClientAccountDto.class).getAccountNumber();
			if (accountNumber == null || accountNumber.isBlank()) {
				throw new ValidationException("An account number is required");
			}

			boolean linked = clientAccountService.getClientAccounts(requireClientId(request), false).stream()
					.anyMatch(account -> accountNumber.equals(account.getAccountNumber()));
			if (linked) {
				throw new ValidationException("Account is already linked to the client");
			}
		}

		@Override
		public String execute(BackOfficeChangeRequest request) {

			var dto = payload(request, ClientAccountDto.class);
			dto.setClientId(requireClientId(request));
			return clientAccountService.post(clientAccountMapper.mapToDomain(dto)).getId();
		}
	}

	@Component
	static class ConfigureApprovalTiers extends AbstractBackOfficeChangeHandler {

		private final ApprovalTierService approvalTierService;

		ConfigureApprovalTiers(ObjectMapper objectMapper, ApprovalTierService approvalTierService) {

			super(objectMapper);
			this.approvalTierService = approvalTierService;
		}

		@Override
		public BackOfficeOperation operation() {

			return BackOfficeOperation.CONFIGURE_APPROVAL_TIERS;
		}

		@Override
		public void validate(BackOfficeChangeRequest request) {

			// The full tier ruleset (sequential levels, one level per user, satisfiable quorums,
			// increasing limits) — run at capture so an unsatisfiable mandate never reaches a checker.
			approvalTierService.validateTiers(requireClientId(request),
					payload(request, SaveApprovalTiersRequest.class).getTiers());
		}

		/**
		 * The tiers as they stand today. Without this the checker approves a replace-all rewrite of the
		 * mandate deciding who may authorise this client's payments with nothing to compare it against —
		 * and the moved-target check, which is what stops two officers overwriting each other, can never
		 * fire on the one record where that matters most.
		 *
		 * <p>Only the fields a save can change are captured, in a FIXED order: an unordered snapshot
		 * compares unequal to itself across a restart and would refuse an untouched mandate.
		 */
		@Override
		public String snapshot(BackOfficeChangeRequest request) {

			var levels = approvalTierService.getTiers(requireClientId(request)).stream()
					.sorted(Comparator.comparingInt(ApprovalTier::getTierLevel))
					.map(tier -> {
						var state = new LinkedHashMap<String, Object>();
						state.put("tierLevel", tier.getTierLevel());
						state.put("name", tier.getName());
						state.put("requiredApprovals", tier.getRequiredApprovals());
						state.put("members", tier.getMembers() == null ? List.<String>of()
								: tier.getMembers().stream().map(User::getId).sorted().toList());
						state.put("limits", tier.getLimits() == null ? List.<String>of()
								: tier.getLimits().stream()
										.map(limit -> String.format("%s:%s", limit.getCurrency(), limit.getMaxAmount()))
										.sorted().toList());
						return state;
					})
					.toList();

			return json(Map.of("tiers", levels));
		}

		@Override
		public String execute(BackOfficeChangeRequest request) {

			var clientId = requireClientId(request);
			approvalTierService.saveTiers(clientId, payload(request, SaveApprovalTiersRequest.class).getTiers());
			return clientId;
		}
	}

	@Component
	static class CreateIndividualClient extends AbstractBackOfficeChangeHandler {

		private final IndividualOnboardingService onboardingService;
		private final UserService                 userService;
		private final PendingUsernameGuard        pendingUsernames;

		CreateIndividualClient(ObjectMapper objectMapper, IndividualOnboardingService onboardingService,
		                       UserService userService, PendingUsernameGuard pendingUsernames) {

			super(objectMapper);
			this.onboardingService = onboardingService;
			this.userService = userService;
			this.pendingUsernames = pendingUsernames;
		}

		@Override
		public BackOfficeOperation operation() {

			return BackOfficeOperation.CREATE_INDIVIDUAL_CLIENT;
		}

		@Override
		public void validate(BackOfficeChangeRequest request) throws ValidationException {

			var dto = payload(request, IndividualOnboardingDto.class);
			if (dto.getUsername() != null && !userService.isUsernameAvailable(dto.getUsername())) {
				throw new ValidationException(String.format("The username %s is already taken", dto.getUsername()));
			}
			pendingUsernames.requireNotPending(dto.getUsername());
		}

		@Override
		public String execute(BackOfficeChangeRequest request) {

			// One call creates the participant, its single user AND emails the credentials — which is
			// why the CREATE itself is gated here, unlike the corporate shell, which issues nothing.
			return onboardingService.onboardIndividual(payload(request, IndividualOnboardingDto.class)).getId();
		}
	}
}
