package zw.co.innbucks.online.banking.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.ProfileAccessDto;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ClientNotice;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.UserProfileAccessService;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("ClientChangeNotices — what a client is told once a back office change applies")
class ClientChangeNoticesTest {

	private static final String CLIENT_ID = "client-1";
	private static final String USER_ID   = "user-1";

	private final ObjectMapper objectMapper = new ObjectMapper();

	@Mock private NotificationService      notificationService;
	@Mock private ParticipantService       participantService;
	@Mock private UserService              userService;
	@Mock private ClientAccountService     clientAccountService;
	@Mock private UserProfileAccessService profileAccessService;

	private ClientChangeNotices notices;

	@BeforeEach
	void setUp() {

		notices = new ClientChangeNotices(objectMapper, notificationService, participantService, userService,
				clientAccountService, profileAccessService);
	}

	@AfterEach
	void clearSynchronization() {

		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.clearSynchronization();
		}
	}

	private BackOfficeChangeRequest request(BackOfficeOperation operation, String targetId, Map<String, ?> payload)
			throws Exception {

		var request = BackOfficeChangeRequest.builder()
				.operation(operation)
				.clientId(CLIENT_ID)
				.targetId(targetId)
				.payload(payload == null ? null : objectMapper.writeValueAsString(payload))
				.build();
		request.setId("request-1");
		return request;
	}

	private Participant company() throws ValidationException {

		var company = Participant.builder().name("Kopje Hardware (Pvt) Ltd").email("accounts@kopje.test")
				.participantType(ParticipantType.CORPORATE).authType(AuthType.SIMPLE).twoFactorAuthEnabled(true)
				.active(true).build();
		company.setId(CLIENT_ID);
		when(participantService.findByIdAndValidate(CLIENT_ID)).thenReturn(company);
		return company;
	}

	private User clientUser() {

		var user = User.builder().firstName("Rudo").lastName("Moyo").email("rudo@kopje.test")
				.msisdn("263771234567").active(true).build();
		user.setId(USER_ID);
		when(userService.getClientUser(CLIENT_ID, USER_ID)).thenReturn(Optional.of(user));
		return user;
	}

	@Nested
	@DisplayName("who is told what")
	class WhoIsTold {

		@Test
		@DisplayName("a new client's own Welcome email is their notice, so nothing more is sent")
		void onboardingSendsNothingMore() throws Exception {

			assertThat(notices.prepare(request(BackOfficeOperation.CREATE_INDIVIDUAL_CLIENT, null,
					Map.of("firstName", "Sedrick")))).isEmpty();
			assertThat(notices.prepare(request(BackOfficeOperation.BULK_ONBOARD_INDIVIDUALS, null, Map.of())))
					.isEmpty();
			assertThat(notices.prepare(request(BackOfficeOperation.BULK_ONBOARD_CORPORATES, null, Map.of())))
					.isEmpty();
		}

		@Test
		@DisplayName("a new corporate user: the company is told who was added")
		void newUserTellsTheCompany() throws Exception {

			company();

			var sent = notices.prepare(request(BackOfficeOperation.CREATE_CORPORATE_USER, null, Map.of(
					"firstName", "Farai", "lastName", "Ncube", "credential", Map.of("username", "fncube"))));

			assertThat(sent).singleElement().satisfies(notice -> {
				assertThat(notice.recipients()).containsExactly("accounts@kopje.test");
				assertThat(notice.name()).isEqualTo("Kopje Hardware (Pvt) Ltd");
				assertThat(notice.headline()).startsWith("A new user has been added");
				assertThat(notice.details()).containsEntry("Name", "Farai Ncube").containsEntry("Username", "fncube");
			});
		}

		@Test
		@DisplayName("an account linked or removed is named by its last four digits only")
		void accountsAreMasked() throws Exception {

			company();
			var linked = notices.prepare(request(BackOfficeOperation.LINK_CLIENT_ACCOUNT, null,
					Map.of("accountNumber", "1000000002")));
			assertThat(linked).singleElement().satisfies(notice -> {
				assertThat(notice.headline()).isEqualTo("An account has been linked to your online banking profile.");
				assertThat(notice.details()).containsExactly(Map.entry("Account", "ending 0002"));
			});

			when(clientAccountService.getClientAccount(CLIENT_ID, "account-5"))
					.thenReturn(Optional.of(ClientAccount.builder().accountNumber("1000000005").build()));
			var removed = notices.prepare(request(BackOfficeOperation.UNLINK_CLIENT_ACCOUNT, "account-5", null));
			assertThat(removed).singleElement().satisfies(notice -> {
				assertThat(notice.headline()).startsWith("An account has been removed");
				assertThat(notice.details()).containsExactly(Map.entry("Account", "ending 0005"));
			});
		}

		@Test
		@DisplayName("a changed email is told at the OLD address as well as the new one")
		void changedEmailTellsBothAddresses() throws Exception {

			company();

			var sent = notices.prepare(request(BackOfficeOperation.UPDATE_CLIENT_DETAILS, null, Map.of(
					"name", "Kopje Hardware (Pvt) Ltd", "email", "finance@kopje.test", "authType", "TIERED",
					"twoFactorAuthEnabled", false, "rtgsStpEnabled", true)));

			assertThat(sent).singleElement().satisfies(notice -> {
				assertThat(notice.recipients()).containsExactly("accounts@kopje.test", "finance@kopje.test");
				// Only what changed, in words the client would use; an unchanged name is not listed.
				assertThat(notice.details()).containsExactly(
						Map.entry("Email", "finance@kopje.test"),
						Map.entry("Payment approval type", "Tiered"),
						Map.entry("Confirmation codes for payments", "Off"));
			});
		}

		@Test
		@DisplayName("a deactivated individual is spoken to directly, a company about its users")
		void statusWordingFitsTheClient() throws Exception {

			var company = company();
			var companySent = notices.prepare(request(BackOfficeOperation.CHANGE_CLIENT_STATUS, null,
					Map.of("status", "INACTIVE")));
			assertThat(companySent).singleElement().extracting(ClientNotice::headline).isEqualTo(
					"Your online banking profile has been deactivated. Its users cannot sign in until it is reactivated.");

			company.setParticipantType(ParticipantType.INDIVIDUAL);
			var individualSent = notices.prepare(request(BackOfficeOperation.CHANGE_CLIENT_STATUS, null,
					Map.of("status", "ACTIVE")));
			assertThat(individualSent).singleElement().extracting(ClientNotice::headline).isEqualTo(
					"Your online banking profile has been reactivated. You can sign in again.");
		}

		@Test
		@DisplayName("a user's own change goes to that user, naming the profile")
		void userChangesGoToTheUser() throws Exception {

			company();
			clientUser();

			var sent = notices.prepare(request(BackOfficeOperation.CHANGE_USER_STATUS, USER_ID,
					Map.of("status", "INACTIVE")));

			assertThat(sent).singleElement().satisfies(notice -> {
				assertThat(notice.recipients()).containsExactly("rudo@kopje.test");
				assertThat(notice.name()).isEqualTo("Rudo");
				assertThat(notice.headline()).startsWith("Your online banking access has been deactivated.");
				assertThat(notice.details()).containsExactly(Map.entry("Profile", "Kopje Hardware (Pvt) Ltd"));
			});
		}

		@Test
		@DisplayName("a username-only change is left to the username email that already goes out")
		void usernameOnlyChangeSendsNothingMore() throws Exception {

			company();
			clientUser();

			assertThat(notices.prepare(request(BackOfficeOperation.UPDATE_USER_DETAILS, USER_ID, Map.of(
					"firstName", "Rudo", "lastName", "Moyo", "email", "rudo@kopje.test",
					"msisdn", "0771234567", "username", "rudo.moyo")))).isEmpty();

			var renamed = notices.prepare(request(BackOfficeOperation.UPDATE_USER_DETAILS, USER_ID, Map.of(
					"firstName", "Rudo", "lastName", "Dube", "email", "rudo.dube@kopje.test")));
			assertThat(renamed).singleElement().satisfies(notice -> {
				assertThat(notice.recipients()).containsExactly("rudo@kopje.test", "rudo.dube@kopje.test");
				assertThat(notice.details()).containsOnlyKeys("Profile", "Last name", "Email");
			});
		}

		@Test
		@DisplayName("a removed user is told, and so is the company")
		void removedUserAndCompanyAreBothTold() throws Exception {

			company();
			clientUser();

			var sent = notices.prepare(request(BackOfficeOperation.DELETE_CORPORATE_USER, USER_ID, null));

			assertThat(sent).extracting(notice -> notice.recipients().get(0))
					.containsExactly("rudo@kopje.test", "accounts@kopje.test");
			assertThat(sent.get(1).details()).containsEntry("Name", "Rudo Moyo");
		}

		@Test
		@DisplayName("access to another profile: the user is told, and so is the profile's owner")
		void profileAccessTellsBothSides() throws Exception {

			var user = User.builder().firstName("Tawanda").lastName("Mpofu").email("tawanda@person.test").build();
			when(userService.get(USER_ID)).thenReturn(Optional.of(user));
			var company = company();

			var granted = notices.prepare(request(BackOfficeOperation.GRANT_PROFILE_ACCESS, null,
					Map.of("userId", USER_ID, "participantId", CLIENT_ID)));
			assertThat(granted).extracting(notice -> notice.recipients().get(0))
					.containsExactly("tawanda@person.test", "accounts@kopje.test");
			assertThat(granted.get(0).details()).containsEntry("Profile", "Kopje Hardware (Pvt) Ltd");

			when(profileAccessService.getProfileAccess(USER_ID)).thenReturn(List.of(ProfileAccessDto.builder()
					.linkId("link-1").participantId(company.getId()).participantName(company.getName()).build()));
			var revoked = notices.prepare(request(BackOfficeOperation.REVOKE_PROFILE_ACCESS, "link-1",
					Map.of("userId", USER_ID)));
			assertThat(revoked).hasSize(2);
			assertThat(revoked.get(1).details()).containsEntry("Name", "Tawanda Mpofu");
		}

		@Test
		@DisplayName("every operation has a decision, and none throws when the record is gone")
		void everyOperationIsDecidedAndNeverThrows() throws Exception {

			when(participantService.findByIdAndValidate(anyString()))
					.thenThrow(new ValidationException("Client not found"));

			for (var operation : BackOfficeOperation.values()) {
				assertThat(notices.prepare(request(operation, "target-1", Map.of("userId", USER_ID))))
						.as(operation.name()).isEmpty();
			}
		}

		@Test
		@DisplayName("a client with no usable email address is skipped rather than mailed")
		void noAddressNoNotice() throws Exception {

			company().setEmail("banking.innbucks.co.zw");

			assertThat(notices.prepare(request(BackOfficeOperation.CONFIGURE_APPROVAL_TIERS, null, Map.of())))
					.isEmpty();
		}
	}

	@Nested
	@DisplayName("sending")
	class Sending {

		private final ClientNotice notice = ClientNotice.to("Rudo <script>", "Your online banking details have "
				+ "been changed.", "old@kopje.test", "new@kopje.test", "OLD@kopje.test")
				.with("Email", "new@kopje.test");

		@Test
		@DisplayName("waits for the commit, then sends each address its own copy")
		void waitsForTheCommit() {

			TransactionSynchronizationManager.initSynchronization();

			notices.sendAfterCommit(List.of(notice));
			verify(notificationService, never()).sendEmail(any(String[].class), anyString(), anyString(), anyBoolean());

			TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);

			var to = ArgumentCaptor.forClass(String[].class);
			var body = ArgumentCaptor.forClass(String.class);
			verify(notificationService, times(2)).sendEmail(to.capture(), eq(ClientChangeNotices.SUBJECT),
					body.capture(), eq(true));
			assertThat(to.getAllValues()).extracting(Arrays::asList)
					.containsExactly(List.of("old@kopje.test"), List.of("new@kopje.test"));
			assertThat(body.getValue())
					.contains("Hello Rudo &lt;script&gt;,")
					.contains("<li>Email: <b>new@kopje.test</b></li>")
					.contains("If you did not expect this change")
					.doesNotContain("<script>");
		}

		@Test
		@DisplayName("a rolled-back change sends nothing")
		void rollbackSendsNothing() {

			TransactionSynchronizationManager.initSynchronization();

			notices.sendAfterCommit(List.of(notice));
			TransactionSynchronizationManager.getSynchronizations()
					.forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

			verify(notificationService, never()).sendEmail(any(String[].class), anyString(), anyString(), anyBoolean());
		}

		@Test
		@DisplayName("outside a transaction it sends at once, and one failed address does not stop the next")
		void oneFailureDoesNotStopTheRest() {

			doThrow(new IllegalStateException("mail down")).when(notificationService)
					.sendEmail(eq(new String[]{"old@kopje.test"}), anyString(), anyString(), anyBoolean());

			notices.sendAfterCommit(List.of(notice));

			verify(notificationService).sendEmail(eq(new String[]{"new@kopje.test"}), anyString(), anyString(),
					anyBoolean());
		}

		@Test
		@DisplayName("a company registered from a file is told which accounts were linked")
		void corporateRegisteredListsItsAccounts() {

			var registered = notices.corporateRegistered("Kopje Hardware (Pvt) Ltd", "accounts@kopje.test",
					List.of("1000000002", "1000000005"));

			assertThat(registered.recipients()).containsExactly("accounts@kopje.test");
			assertThat(registered.details()).containsExactly(
					Map.entry("Account 1", "ending 0002"), Map.entry("Account 2", "ending 0005"));
		}
	}
}
