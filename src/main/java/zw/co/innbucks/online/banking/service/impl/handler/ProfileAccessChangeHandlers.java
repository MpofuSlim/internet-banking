package zw.co.innbucks.online.banking.service.impl.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.ProfileAccessChangeDto;
import zw.co.innbucks.online.banking.domain.dto.ProfileAccessDto;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;
import zw.co.innbucks.online.banking.service.UserProfileAccessService;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * The four profile-access handlers. A profile link decides who may act — and move money — at a
 * company they do not belong to, which is why granting, re-mandating, suspending and revoking one
 * all sit behind the same second pair of eyes as any other change to a client's users.
 */
@Slf4j
public final class ProfileAccessChangeHandlers {

	private ProfileAccessChangeHandlers() {

	}

	/** The service and the link lookup all four share. */
	abstract static class ProfileAccessHandler extends AbstractBackOfficeChangeHandler {

		protected final UserProfileAccessService profileAccessService;

		ProfileAccessHandler(ObjectMapper objectMapper, UserProfileAccessService profileAccessService) {

			super(objectMapper);
			this.profileAccessService = profileAccessService;
		}

		/** The link the request targets, refusing loudly once it no longer exists. */
		@SneakyThrows
		protected ProfileAccessDto link(BackOfficeChangeRequest request) {

			var linkId = requireTargetId(request);
			return profileAccessService.getProfileAccess(userId(request)).stream()
					.filter(access -> linkId.equals(access.getLinkId()))
					.findFirst()
					.orElseThrow(() -> new ValidationException("That profile access no longer exists"));
		}

		@SneakyThrows
		protected String userId(BackOfficeChangeRequest request) {

			var userId = payload(request, ProfileAccessChangeDto.class).getUserId();
			if (userId == null || userId.isBlank()) {
				throw new ValidationException("The request does not name whose profile access it changes");
			}
			return userId;
		}

		/**
		 * An empty mandate is legitimate — it grants sign-in and nothing else — so a missing list reads
		 * as empty rather than refusing the request.
		 */
		protected static List<String> permissions(ProfileAccessChangeDto change) {

			return change.getPermissions() == null ? List.of() : change.getPermissions();
		}
	}

	@Component
	static class GrantProfileAccess extends ProfileAccessHandler {

		GrantProfileAccess(ObjectMapper objectMapper, UserProfileAccessService profileAccessService) {

			super(objectMapper, profileAccessService);
		}

		@Override
		public BackOfficeOperation operation() {

			return BackOfficeOperation.GRANT_PROFILE_ACCESS;
		}

		@Override
		public String execute(BackOfficeChangeRequest request) {

			var change = payload(request, ProfileAccessChangeDto.class);
			return profileAccessService.grantAccess(userId(request), change.getParticipantId(),
					new HashSet<>(permissions(change))).getLinkId();
		}
	}

	@Component
	static class UpdateProfileAccessPermissions extends ProfileAccessHandler {

		UpdateProfileAccessPermissions(ObjectMapper objectMapper, UserProfileAccessService profileAccessService) {

			super(objectMapper, profileAccessService);
		}

		@Override
		public BackOfficeOperation operation() {

			return BackOfficeOperation.UPDATE_PROFILE_ACCESS_PERMISSIONS;
		}

		@Override
		public String snapshot(BackOfficeChangeRequest request) {

			// Sorted so an unchanged mandate always serialises identically — an unordered set would read
			// as a concurrent change and refuse a request nobody had touched.
			var link = link(request);
			return json(Map.of("permissions",
					link.getPermissions() == null ? new TreeSet<String>() : new TreeSet<>(link.getPermissions())));
		}

		@Override
		public String execute(BackOfficeChangeRequest request) {

			var change = payload(request, ProfileAccessChangeDto.class);
			return profileAccessService.updateAccess(userId(request), requireTargetId(request),
					new HashSet<>(permissions(change))).getLinkId();
		}
	}

	@Component
	static class ChangeProfileAccessStatus extends ProfileAccessHandler {

		ChangeProfileAccessStatus(ObjectMapper objectMapper, UserProfileAccessService profileAccessService) {

			super(objectMapper, profileAccessService);
		}

		@Override
		public BackOfficeOperation operation() {

			return BackOfficeOperation.CHANGE_PROFILE_ACCESS_STATUS;
		}

		@Override
		public String snapshot(BackOfficeChangeRequest request) {

			return json(Map.of("active", link(request).isActive()));
		}

		@Override
		public String execute(BackOfficeChangeRequest request) {

			var change = payload(request, ProfileAccessChangeDto.class);
			return profileAccessService.setAccessActive(userId(request), requireTargetId(request),
					Boolean.TRUE.equals(change.getActive())).getLinkId();
		}
	}

	@Component
	static class RevokeProfileAccess extends ProfileAccessHandler {

		RevokeProfileAccess(ObjectMapper objectMapper, UserProfileAccessService profileAccessService) {

			super(objectMapper, profileAccessService);
		}

		@Override
		public BackOfficeOperation operation() {

			return BackOfficeOperation.REVOKE_PROFILE_ACCESS;
		}

		@Override
		public String snapshot(BackOfficeChangeRequest request) {

			// A revoke carries no values of its own, so the snapshot is what proves the link being
			// removed is still the link the maker looked at.
			var link = link(request);
			return json(Map.of("participantId", String.valueOf(link.getParticipantId()),
					"active", link.isActive()));
		}

		@Override
		public String execute(BackOfficeChangeRequest request) {

			var linkId = requireTargetId(request);
			profileAccessService.revokeAccess(userId(request), linkId);
			return linkId;
		}
	}
}
