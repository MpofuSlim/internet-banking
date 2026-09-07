package zw.co.innbucks.online.banking.service.impl.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeChangeRequestStatus;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;
import zw.co.innbucks.online.banking.repository.BackOfficeChangeRequestRepository;

import java.util.List;

/**
 * Refuses a capture whose username is already on its way in through ANOTHER pending request.
 *
 * <p>The one-in-flight guard in the service is keyed on the record a request targets, and a create
 * targets nothing yet — so it is deliberately unconstrained there and relies on capture-time
 * validation instead. Checking the username only against users that EXIST leaves a gap exactly the
 * width of the queue: two captures of the same new user both pass, a checker approves the second in
 * good faith, and it dies at apply time as "Approved but not applied" — an approval spent on a
 * request that could never have succeeded, and a failure surface lit for nothing.
 *
 * <p>Both create operations are scanned, whichever one is capturing: usernames are one namespace,
 * so a corporate user and an individual profile queued under the same name collide just the same.
 * Pending creates are few and the payload is already JSON, so reading each one is cheaper than a
 * second column to keep in step with the payload.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class PendingUsernameGuard {

	private static final List<BackOfficeOperation> CREATES =
			List.of(BackOfficeOperation.CREATE_CORPORATE_USER, BackOfficeOperation.CREATE_INDIVIDUAL_CLIENT);

	private final BackOfficeChangeRequestRepository repository;
	private final ObjectMapper                      objectMapper;

	/**
	 * Case-insensitive, matching {@code CredentialService.isUsernameTaken}: the username that will be
	 * refused at apply time is the one that would be refused here.
	 */
	@SneakyThrows
	void requireNotPending(String username) throws ValidationException {

		if (username == null || username.isBlank()) {
			return;
		}
		var wanted = username.trim();

		var pending = repository.findAllByOperationInAndStatus(CREATES,
				BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION);
		for (var request : pending) {
			if (wanted.equalsIgnoreCase(usernameOf(request))) {
				throw new ValidationException(String.format(
						"A request to create the user %s is already awaiting approval — wait for it to be "
								+ "decided or cancelled", wanted));
			}
		}
	}

	/**
	 * Where each create keeps its username. Read as a tree rather than through the DTOs so an
	 * unreadable payload (which the approval path reports on its own request) cannot block every
	 * other maker's capture: it simply has no username to collide with.
	 */
	private String usernameOf(BackOfficeChangeRequest request) {

		try {
			var root = objectMapper.readTree(request.getPayload());
			var node = request.getOperation() == BackOfficeOperation.CREATE_CORPORATE_USER
					? root.at("/credential/username")
					: root.at("/username");
			return node.isMissingNode() || node.isNull() ? null : node.asText();
		} catch (Exception e) {
			log.warn("Unreadable payload on pending change request {} ({}); skipped by the username guard",
					request.getId(), request.getOperation());
			return null;
		}
	}
}
