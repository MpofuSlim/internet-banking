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
 * <p>Every create operation is scanned, whichever one is capturing: usernames are one namespace,
 * so a corporate user and an individual profile queued under the same name collide just the same —
 * and so does a username inside a file of individuals waiting for its one approval.
 *
 * <p>Corporate names get the same treatment for files of corporates: a name already on its way in
 * through another pending file would only fail on the second file's apply.
 * Pending creates are few and the payload is already JSON, so reading each one is cheaper than a
 * second column to keep in step with the payload.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PendingUsernameGuard {

	private static final List<BackOfficeOperation> CREATES =
			List.of(BackOfficeOperation.CREATE_CORPORATE_USER, BackOfficeOperation.CREATE_INDIVIDUAL_CLIENT,
					BackOfficeOperation.BULK_ONBOARD_INDIVIDUALS);

	private final BackOfficeChangeRequestRepository repository;
	private final ObjectMapper                      objectMapper;

	/**
	 * Case-insensitive, matching {@code CredentialService.isUsernameTaken}: the username that will be
	 * refused at apply time is the one that would be refused here.
	 */
	@SneakyThrows
	public void requireNotPending(String username) throws ValidationException {

		if (username == null || username.isBlank()) {
			return;
		}
		var wanted = username.trim();

		var pending = repository.findAllByOperationInAndStatus(CREATES,
				BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION);
		for (var request : pending) {
			if (usernamesOf(request).stream().anyMatch(wanted::equalsIgnoreCase)) {
				throw new ValidationException(String.format(
						"A request to create the user %s is already awaiting approval — wait for it to be "
								+ "decided or cancelled", wanted));
			}
		}
	}

	/**
	 * Refuses a corporate name already on its way in through another pending file of corporates.
	 * Compared without regard to case, like the file's own duplicate check.
	 */
	@SneakyThrows
	public void requireCorporateNameNotPending(String name) throws ValidationException {

		if (name == null || name.isBlank()) {
			return;
		}
		var wanted = name.trim();
		var pending = repository.findAllByOperationInAndStatus(List.of(BackOfficeOperation.BULK_ONBOARD_CORPORATES),
				BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION);
		for (var request : pending) {
			if (rowValues(request, "/name").stream().anyMatch(wanted::equalsIgnoreCase)) {
				throw new ValidationException(String.format(
						"A file onboarding the corporate %s is already awaiting approval — wait for it to be "
								+ "decided or cancelled", wanted));
			}
		}
	}

	/**
	 * Where each create keeps its username(s). Read as a tree rather than through the DTOs so an
	 * unreadable payload (which the approval path reports on its own request) cannot block every
	 * other maker's capture: it simply has no username to collide with.
	 */
	private List<String> usernamesOf(BackOfficeChangeRequest request) {

		return switch (request.getOperation()) {
			case CREATE_CORPORATE_USER -> valueAt(request, "/credential/username");
			case BULK_ONBOARD_INDIVIDUALS -> rowValues(request, "/username");
			default -> valueAt(request, "/username");
		};
	}

	private List<String> valueAt(BackOfficeChangeRequest request, String pointer) {

		try {
			var node = objectMapper.readTree(request.getPayload()).at(pointer);
			return node.isMissingNode() || node.isNull() ? List.of() : List.of(node.asText());
		} catch (Exception e) {
			log.warn("Unreadable payload on pending change request {} ({}); skipped by the username guard",
					request.getId(), request.getOperation());
			return List.of();
		}
	}

	/** One value from every row of a file request's payload ({@code rows[*]} + pointer). */
	private List<String> rowValues(BackOfficeChangeRequest request, String pointer) {

		try {
			var rows = objectMapper.readTree(request.getPayload()).at("/rows");
			var values = new java.util.ArrayList<String>();
			if (rows.isArray()) {
				rows.forEach(row -> {
					var node = row.at(pointer);
					if (!node.isMissingNode() && !node.isNull()) {
						values.add(node.asText());
					}
				});
			}
			return values;
		} catch (Exception e) {
			log.warn("Unreadable payload on pending change request {} ({}); skipped by the pending guard",
					request.getId(), request.getOperation());
			return List.of();
		}
	}
}
