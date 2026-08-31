package zw.co.innbucks.online.banking.service.impl.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.StatusUpdateDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateClientDetailsDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateUserDetailsDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateUserPermissionsDto;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.enums.Status;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ClientConversionService;
import zw.co.innbucks.online.banking.service.IndividualProfileService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.impl.UserService;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeSet;

/**
 * The maintenance handlers — changes to a client that already exists.
 *
 * <p>Each {@code snapshot} is what the checker's old/new diff is built from AND what the service
 * re-compares before applying: a request sits in the queue for as long as it takes somebody to look
 * at it, and in that time another officer may have changed the very record it edits. Applying a
 * stale capture would silently undo their change, so a moved target refuses instead.
 *
 * <p>Snapshots deliberately carry only the fields the operation can change. A snapshot over the
 * whole record would refuse a request because an unrelated column moved — a diff nobody can act on,
 * and a queue that empties itself into failures.
 */
@Slf4j
public final class ClientMaintenanceChangeHandlers {

	private ClientMaintenanceChangeHandlers() {

	}

	@Component
	static class UpdateClientDetails extends AbstractBackOfficeChangeHandler {

		private final ParticipantService participantService;

		UpdateClientDetails(ObjectMapper objectMapper, ParticipantService participantService) {

			super(objectMapper);
			this.participantService = participantService;
		}

		@Override
		public BackOfficeOperation operation() {

			return BackOfficeOperation.UPDATE_CLIENT_DETAILS;
		}

		@Override
		public String snapshot(BackOfficeChangeRequest request) throws ValidationException {

			var participant = participantService.findByIdAndValidate(requireClientId(request));
			Map<String, Object> state = new LinkedHashMap<>();
			state.put("name", participant.getName());
			state.put("email", participant.getEmail());
			state.put("authType", String.valueOf(participant.getAuthType()));
			state.put("twoFactorAuthEnabled", participant.isTwoFactorAuthEnabled());
			state.put("rtgsStpEnabled", participant.isRtgsStpEnabled());
			return json(state);
		}

		@Override
		public String execute(BackOfficeChangeRequest request) {

			var clientId = requireClientId(request);
			participantService.updateClientDetails(clientId, payload(request, UpdateClientDetailsDto.class));
			return clientId;
		}
	}

	@Component
	static class ChangeClientStatus extends AbstractBackOfficeChangeHandler {

		private final ParticipantService participantService;

		ChangeClientStatus(ObjectMapper objectMapper, ParticipantService participantService) {

			super(objectMapper);
			this.participantService = participantService;
		}

		@Override
		public BackOfficeOperation operation() {

			return BackOfficeOperation.CHANGE_CLIENT_STATUS;
		}

		@Override
		public String snapshot(BackOfficeChangeRequest request) throws ValidationException {

			// Keyed "status" with the payload's own ACTIVE/INACTIVE vocabulary, not a boolean "active":
			// the checker's comparison lines the before and after up BY FIELD NAME, so a snapshot that
			// names the same fact differently produces two half-empty rows instead of one that shows
			// the change.
			return json(state("status", statusOf(
					participantService.findByIdAndValidate(requireClientId(request)).isActive())));
		}

		@Override
		public String execute(BackOfficeChangeRequest request) {

			var clientId = requireClientId(request);
			var dto = payload(request, StatusUpdateDto.class);
			participantService.changeActiveStatus(clientId, Status.ACTIVE == dto.getStatus());
			return clientId;
		}
	}

	@Component
	static class UpdateUserDetails extends AbstractBackOfficeChangeHandler {

		private final UserService userService;

		UpdateUserDetails(ObjectMapper objectMapper, UserService userService) {

			super(objectMapper);
			this.userService = userService;
		}

		@Override
		public BackOfficeOperation operation() {

			return BackOfficeOperation.UPDATE_USER_DETAILS;
		}

		@Override
		public String snapshot(BackOfficeChangeRequest request) throws ValidationException {

			var user = user(userService, request);
			Map<String, Object> state = new LinkedHashMap<>();
			state.put("firstName", user.getFirstName());
			state.put("lastName", user.getLastName());
			state.put("email", user.getEmail());
			state.put("msisdn", user.getMsisdn());
			state.put("username", user.getCredential() == null ? null : user.getCredential().getUsername());
			return json(state);
		}

		@Override
		public String execute(BackOfficeChangeRequest request) {

			var userId = requireTargetId(request);
			userService.updateUserDetails(requireClientId(request), userId,
					payload(request, UpdateUserDetailsDto.class));
			return userId;
		}
	}

	@Component
	static class UpdateUserPermissions extends AbstractBackOfficeChangeHandler {

		private final UserService userService;

		UpdateUserPermissions(ObjectMapper objectMapper, UserService userService) {

			super(objectMapper);
			this.userService = userService;
		}

		@Override
		public BackOfficeOperation operation() {

			return BackOfficeOperation.UPDATE_USER_PERMISSIONS;
		}

		@Override
		public String snapshot(BackOfficeChangeRequest request) throws ValidationException {

			// Sorted, so the same mandate always serialises the same way — an unordered set would make
			// two identical mandates look like a concurrent change and refuse a legitimate request.
			return json(state("permissions", permissionNames(user(userService, request))));
		}

		@Override
		public String execute(BackOfficeChangeRequest request) {

			var userId = requireTargetId(request);
			userService.updateUserPermissions(requireClientId(request), userId,
					payload(request, UpdateUserPermissionsDto.class));
			return userId;
		}
	}

	@Component
	static class ChangeUserStatus extends AbstractBackOfficeChangeHandler {

		private final UserService userService;

		ChangeUserStatus(ObjectMapper objectMapper, UserService userService) {

			super(objectMapper);
			this.userService = userService;
		}

		@Override
		public BackOfficeOperation operation() {

			return BackOfficeOperation.CHANGE_USER_STATUS;
		}

		@Override
		public String snapshot(BackOfficeChangeRequest request) throws ValidationException {

			// Same field name and vocabulary as the payload — see the client-status handler above.
			return json(state("status", statusOf(user(userService, request).isActive())));
		}

		@Override
		public String execute(BackOfficeChangeRequest request) {

			var userId = requireTargetId(request);
			var dto = payload(request, StatusUpdateDto.class);
			// The id the request targets wins over the id in the body: the capture endpoint checked the
			// former against the client in the URL.
			dto.setId(userId);
			userService.updateUserStatus(requireClientId(request), dto);
			return userId;
		}
	}

	@Component
	static class DeleteCorporateUser extends AbstractBackOfficeChangeHandler {

		private final UserService userService;

		DeleteCorporateUser(ObjectMapper objectMapper, UserService userService) {

			super(objectMapper);
			this.userService = userService;
		}

		@Override
		public BackOfficeOperation operation() {

			return BackOfficeOperation.DELETE_CORPORATE_USER;
		}

		@Override
		public String snapshot(BackOfficeChangeRequest request) throws ValidationException {

			// A deletion carries no payload, so the snapshot is what proves the person being deleted is
			// still the person the maker looked at — a reused id must never delete somebody else.
			var user = user(userService, request);
			return json(state("email", String.valueOf(user.getEmail()), "active", user.isActive()));
		}

		@Override
		public String execute(BackOfficeChangeRequest request) {

			var userId = requireTargetId(request);
			userService.deleteUser(requireClientId(request), userId);
			return userId;
		}
	}

	@Component
	static class UnlinkClientAccount extends AbstractBackOfficeChangeHandler {

		private final ClientAccountService clientAccountService;

		UnlinkClientAccount(ObjectMapper objectMapper, ClientAccountService clientAccountService) {

			super(objectMapper);
			this.clientAccountService = clientAccountService;
		}

		@Override
		public BackOfficeOperation operation() {

			return BackOfficeOperation.UNLINK_CLIENT_ACCOUNT;
		}

		@Override
		public String snapshot(BackOfficeChangeRequest request) throws ValidationException {

			var account = clientAccountService.getClientAccount(requireClientId(request), requireTargetId(request))
					.orElseThrow(() -> new ValidationException("That account is no longer linked to this client"));
			return json(state("accountNumber", String.valueOf(account.getAccountNumber())));
		}

		@Override
		public String execute(BackOfficeChangeRequest request) {

			var accountId = requireTargetId(request);
			clientAccountService.unlinkAccount(requireClientId(request), accountId);
			return accountId;
		}
	}

	@Component
	static class ConvertToIndividual extends AbstractBackOfficeChangeHandler {

		private final ClientConversionService conversionService;
		private final ParticipantService      participantService;

		ConvertToIndividual(ObjectMapper objectMapper, ClientConversionService conversionService,
		                    ParticipantService participantService) {

			super(objectMapper);
			this.conversionService = conversionService;
			this.participantService = participantService;
		}

		@Override
		public BackOfficeOperation operation() {

			return BackOfficeOperation.CONVERT_TO_INDIVIDUAL;
		}

		@Override
		public String snapshot(BackOfficeChangeRequest request) throws ValidationException {

			var participant = participantService.findByIdAndValidate(requireClientId(request));
			return json(state("participantType", String.valueOf(participant.getParticipantType()),
					"name", String.valueOf(participant.getName())));
		}

		@Override
		public String execute(BackOfficeChangeRequest request) {

			var clientId = requireClientId(request);
			conversionService.convertToIndividual(clientId);
			return clientId;
		}
	}

	@Component
	static class DeleteIndividualProfile extends AbstractBackOfficeChangeHandler {

		private final IndividualProfileService individualProfileService;
		private final ParticipantService       participantService;

		DeleteIndividualProfile(ObjectMapper objectMapper, IndividualProfileService individualProfileService,
		                        ParticipantService participantService) {

			super(objectMapper);
			this.individualProfileService = individualProfileService;
			this.participantService = participantService;
		}

		@Override
		public BackOfficeOperation operation() {

			return BackOfficeOperation.DELETE_INDIVIDUAL_PROFILE;
		}

		@Override
		public String snapshot(BackOfficeChangeRequest request) throws ValidationException {

			var participant = participantService.findByIdAndValidate(requireClientId(request));
			return json(state("name", String.valueOf(participant.getName()),
					"email", String.valueOf(participant.getEmail())));
		}

		@Override
		public String execute(BackOfficeChangeRequest request) {

			var clientId = requireClientId(request);
			individualProfileService.deleteProfile(clientId);
			return clientId;
		}
	}

	/** The user the request targets, refusing loudly when it no longer belongs to that client. */
	@SneakyThrows
	private static User user(UserService userService, BackOfficeChangeRequest request) {

		var clientId = request.getClientId();
		var userId = request.getTargetId();
		if (clientId == null || userId == null) {
			throw new ValidationException("The request does not name the user it should change");
		}
		return userService.getClientUser(clientId, userId)
				.orElseThrow(() -> new ValidationException("That user no longer belongs to this client"));
	}

	/**
	 * A snapshot with a FIXED key order. {@code Map.of} salts its iteration order per JVM, and the
	 * staleness check compares the two serialised documents as strings — so a multi-entry Map.of
	 * snapshot compares unequal to itself across a restart, or between two nodes, and refuses an
	 * unchanged record as "changed by someone else".
	 */
	private static LinkedHashMap<String, Object> state(Object... keysAndValues) {

		var values = new LinkedHashMap<String, Object>();
		for (int i = 0; i < keysAndValues.length; i += 2) {
			values.put(String.valueOf(keysAndValues[i]), keysAndValues[i + 1]);
		}
		return values;
	}

	/** The status vocabulary the capture payloads use, so before and after are directly comparable. */
	private static String statusOf(boolean active) {

		return active ? String.valueOf(Status.ACTIVE) : String.valueOf(Status.INACTIVE);
	}

	private static TreeSet<String> permissionNames(User user) {

		var names = new TreeSet<String>();
		if (user.getPermissions() != null) {
			user.getPermissions().stream().map(Permission::getName).map(String::valueOf).forEach(names::add);
		}
		return names;
	}
}
