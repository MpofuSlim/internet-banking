package zw.co.innbucks.online.banking.service.impl.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeChangeRequestStatus;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;
import zw.co.innbucks.online.banking.repository.BackOfficeChangeRequestRepository;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The gap this closes was found live: the same new username captured twice on one client queued
 * twice, the checker approved the second in good faith, and it died at apply time as "Approved but
 * not applied". A create has no target record, so the service's one-in-flight key cannot see it —
 * the username inside the payload is the only key there is.
 */
@ExtendWith(MockitoExtension.class)
class PendingUsernameGuardTest {

	@Mock private BackOfficeChangeRequestRepository repository;

	private PendingUsernameGuard guard;

	@BeforeEach
	void setUp() {
		guard = new PendingUsernameGuard(repository, new ObjectMapper());
	}

	private static BackOfficeChangeRequest pending(BackOfficeOperation operation, String payload) {

		return BackOfficeChangeRequest.builder()
				.operation(operation)
				.status(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION)
				.payload(payload)
				.build();
	}

	private void pendingCreates(BackOfficeChangeRequest... requests) {
		when(repository.findAllByOperationInAndStatus(anyCollection(),
				eq(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION))).thenReturn(List.of(requests));
	}

	@Test
	@DisplayName("a corporate user already queued under the same username is refused")
	void refusesUsernamePendingAsCorporateUser() {
		pendingCreates(pending(BackOfficeOperation.CREATE_CORPORATE_USER,
				"{\"firstName\":\"A\",\"credential\":{\"username\":\"qa.dupe\"}}"));

		assertThatThrownBy(() -> guard.requireNotPending("qa.dupe"))
				.isInstanceOf(ValidationException.class)
				.hasMessageContaining("qa.dupe")
				.hasMessageContaining("already awaiting approval");
	}

	@Test
	@DisplayName("an individual profile already queued under the same username is refused too — one namespace")
	void refusesUsernamePendingAsIndividual() {
		pendingCreates(pending(BackOfficeOperation.CREATE_INDIVIDUAL_CLIENT,
				"{\"firstName\":\"A\",\"username\":\"qa.person\"}"));

		assertThatThrownBy(() -> guard.requireNotPending("qa.person"))
				.isInstanceOf(ValidationException.class);
	}

	@Test
	@DisplayName("the comparison ignores case and surrounding whitespace, like the live username check")
	void matchesLikeTheCredentialCheck() {
		pendingCreates(pending(BackOfficeOperation.CREATE_CORPORATE_USER,
				"{\"credential\":{\"username\":\"QA.Dupe\"}}"));

		assertThatThrownBy(() -> guard.requireNotPending("  qa.dupe "))
				.isInstanceOf(ValidationException.class);
	}

	@Test
	@DisplayName("a different pending username is no collision")
	void allowsADifferentUsername() {
		pendingCreates(pending(BackOfficeOperation.CREATE_CORPORATE_USER,
				"{\"credential\":{\"username\":\"qa.other\"}}"));

		assertThatCode(() -> guard.requireNotPending("qa.dupe")).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("an unreadable or username-less pending payload is skipped, never a reason to refuse everyone")
	void skipsPayloadsItCannotRead() {
		pendingCreates(
				pending(BackOfficeOperation.CREATE_CORPORATE_USER, "not json at all"),
				pending(BackOfficeOperation.CREATE_CORPORATE_USER, "{\"credential\":null}"),
				pending(BackOfficeOperation.CREATE_INDIVIDUAL_CLIENT, "{\"username\":null}"));

		assertThatCode(() -> guard.requireNotPending("qa.dupe")).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("no username means nothing to collide with, and the queue is not even read")
	void blankUsernameIsNotChecked() {
		assertThatCode(() -> {
			guard.requireNotPending(null);
			guard.requireNotPending("   ");
		}).doesNotThrowAnyException();

		verifyNoInteractions(repository);
	}

	@Test
	@DisplayName("only the create operations are consulted — the two single creates and the file of individuals")
	void scansOnlyCreates() {
		when(repository.findAllByOperationInAndStatus(any(), eq(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION)))
				.thenReturn(List.of());

		assertThatCode(() -> guard.requireNotPending("qa.dupe")).doesNotThrowAnyException();

		verify(repository).findAllByOperationInAndStatus(
				List.of(BackOfficeOperation.CREATE_CORPORATE_USER, BackOfficeOperation.CREATE_INDIVIDUAL_CLIENT,
						BackOfficeOperation.BULK_ONBOARD_INDIVIDUALS),
				BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION);
	}

	@Test
	@DisplayName("a username inside a pending file of individuals is refused too — the file is one more create")
	void refusesUsernamePendingInsideAFile() {
		pendingCreates(pending(BackOfficeOperation.BULK_ONBOARD_INDIVIDUALS,
				"{\"fileName\":\"f.csv\",\"rows\":[{\"username\":\"a.one\"},{\"username\":\"B.Two\"}]}"));

		assertThatThrownBy(() -> guard.requireNotPending("b.two"))
				.isInstanceOf(ValidationException.class)
				.hasMessageContaining("already awaiting approval");
	}

	@Test
	@DisplayName("a company name inside a pending file of corporates is refused, ignoring case; other names pass")
	void refusesCorporateNamePendingInsideAFile() throws Exception {
		when(repository.findAllByOperationInAndStatus(anyCollection(),
				eq(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION))).thenReturn(List.of(
				pending(BackOfficeOperation.BULK_ONBOARD_CORPORATES, "{\"rows\":[{\"name\":\"Acme (Pvt) Ltd\"}]}"),
				pending(BackOfficeOperation.BULK_ONBOARD_CORPORATES, "not json")));

		assertThatThrownBy(() -> guard.requireCorporateNameNotPending("  acme (pvt) ltd "))
				.isInstanceOf(ValidationException.class)
				.hasMessageContaining("acme (pvt) ltd")
				.hasMessageContaining("already awaiting approval");
		guard.requireCorporateNameNotPending("Other Co");
		guard.requireCorporateNameNotPending(" ");
	}
}
