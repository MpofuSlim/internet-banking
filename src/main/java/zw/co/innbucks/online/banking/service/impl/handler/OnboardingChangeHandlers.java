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
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.online.banking.domain.mapper.UserMapper;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;
import zw.co.innbucks.online.banking.service.ApprovalTierService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.IndividualOnboardingService;
import zw.co.innbucks.online.banking.service.impl.UserService;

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

		private final UserService userService;
		private final UserMapper  userMapper;

		CreateCorporateUser(ObjectMapper objectMapper, UserService userService, UserMapper userMapper) {

			super(objectMapper);
			this.userService = userService;
			this.userMapper = userMapper;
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

		CreateIndividualClient(ObjectMapper objectMapper, IndividualOnboardingService onboardingService,
		                       UserService userService) {

			super(objectMapper);
			this.onboardingService = onboardingService;
			this.userService = userService;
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
		}

		@Override
		public String execute(BackOfficeChangeRequest request) {

			// One call creates the participant, its single user AND emails the credentials — which is
			// why the CREATE itself is gated here, unlike the corporate shell, which issues nothing.
			return onboardingService.onboardIndividual(payload(request, IndividualOnboardingDto.class)).getId();
		}
	}
}
