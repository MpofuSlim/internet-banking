package zw.co.innbucks.online.banking.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import zw.co.innbucks.online.banking.config.SecurityConfig;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// The admin portal is this application with service-config.staff-only on: staff sign in, customers do not.
@ExtendWith(MockitoExtension.class)
class StaffOnlyGateTest {

	@Mock private ParticipantService participantService;

	private ServiceConfig serviceConfig;
	private StaffOnlyGate gate;

	@BeforeEach
	void setUp() {
		serviceConfig = new ServiceConfig();
		gate = new StaffOnlyGate(serviceConfig, participantService);
	}

	private static AuthenticatedUser personAt(String participantId) {
		AuthenticatedUser user = TestFixtures.authenticatedUser();
		user.setParticipantId(participantId);
		user.setHomeParticipantId(participantId);
		return user;
	}

	private void participant(String id, ParticipantType type) {
		Participant participant = new Participant();
		participant.setId(id);
		participant.setParticipantType(type);
		lenient().when(participantService.get(id)).thenReturn(Optional.of(participant));
	}

	@Test
	@DisplayName("off — as it ships — everyone signs in as before, and nothing is looked up")
	void offLetsEveryoneThrough() {
		assertThatCode(() -> gate.check(personAt("acme"))).doesNotThrowAnyException();
		verify(participantService, never()).get(any());
	}

	@Nested
	@DisplayName("on (the admin portal)")
	class On {

		@BeforeEach
		void staffOnly() {
			serviceConfig.setStaffOnly(true);
			participant("bank", ParticipantType.BACK_OFFICE);
			participant("acme", ParticipantType.CORPORATE);
			participant("jane", ParticipantType.INDIVIDUAL);
		}

		@Test
		void staffSignIn() {
			assertThatCode(() -> gate.check(personAt("bank"))).doesNotThrowAnyException();
		}

		// Refused as a wrong password is refused: the sign-in page words every BadCredentialsException the same.
		@Test
		void aCompanyUserIsRefusedLikeAWrongPassword() {
			assertThatThrownBy(() -> gate.check(personAt("acme")))
					.isInstanceOf(StaffOnlyRefusal.class).isInstanceOf(BadCredentialsException.class);
		}

		@Test
		void anIndividualIsRefused() {
			assertThatThrownBy(() -> gate.check(personAt("jane"))).isInstanceOf(StaffOnlyRefusal.class);
		}

		// Staff is decided by the HOME participant: a staff member's session always starts at home, and a
		// customer's home is never the bank.
		@Test
		void itIsTheHomeParticipantThatCounts() {
			AuthenticatedUser customer = personAt("acme");
			customer.setParticipantId("bank");
			assertThatThrownBy(() -> gate.check(customer)).isInstanceOf(StaffOnlyRefusal.class);
		}

		// Fails closed: what cannot be shown to be staff is not staff.
		@Test
		void aParticipantThatCannotBeFoundIsNotStaff() {
			when(participantService.get("gone")).thenReturn(Optional.empty());
			assertThatThrownBy(() -> gate.check(personAt("gone"))).isInstanceOf(StaffOnlyRefusal.class);
		}

		@Test
		void someoneWithNoParticipantIsNotStaff() {
			assertThatThrownBy(() -> gate.check(personAt(null))).isInstanceOf(StaffOnlyRefusal.class);
		}

		@Test
		void aPrincipalOfAnyOtherKindIsNotStaff() {
			assertThatThrownBy(() -> gate.check(User.withUsername("x").password("p").roles("ADMIN").build()))
					.isInstanceOf(StaffOnlyRefusal.class);
		}
	}

	// The gate as the application uses it, inside the sign-in provider: the password is checked FIRST. A wrong
	// password is an ordinary failure (counted towards the lockout), and the gate is only ever asked about
	// someone who gave the right one.
	@Nested
	@DisplayName("inside the sign-in provider")
	class InTheProvider {

		private final UserDetailsService users = mock(UserDetailsService.class);
		private AuthenticationProvider provider;

		@BeforeEach
		void provider() {
			serviceConfig.setStaffOnly(true);
			participant("bank", ParticipantType.BACK_OFFICE);
			participant("acme", ParticipantType.CORPORATE);
			SecurityConfig config = new SecurityConfig(serviceConfig, users, null, null, null, null);
			provider = config.daoAuthenticationProvider(gate);
			((org.springframework.security.authentication.dao.DaoAuthenticationProvider) provider)
					.setPasswordEncoder(new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(4));
		}

		private void signsInWith(String username, String participantId, String password) {
			AuthenticatedUser user = personAt(participantId);
			user.setUsername(username);
			user.setPassword(new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(4).encode(password));
			when(users.loadUserByUsername(username)).thenReturn(user);
		}

		@Test
		void staffWithTheRightPasswordAreSignedIn() {
			signsInWith("officer", "bank", "right");

			var signedIn = provider.authenticate(new UsernamePasswordAuthenticationToken("officer", "right"));

			assertThat(signedIn.isAuthenticated()).isTrue();
		}

		@Test
		void aCustomerWithTheRightPasswordIsRefused() {
			signsInWith("customer", "acme", "right");

			assertThatThrownBy(() -> provider.authenticate(new UsernamePasswordAuthenticationToken("customer", "right")))
					.isInstanceOf(StaffOnlyRefusal.class);
		}

		// Spring announces a failed sign-in only for exception classes it knows. Unmapped, a refusal would leave
		// no LOGIN_FAILED record at all — which is what the first live try showed.
		@Test
		void aRefusalIsAnnouncedAsAFailedSignInSoTheAuditTrailRecordsIt() {
			var events = mock(org.springframework.context.ApplicationEventPublisher.class);
			SecurityConfig config = new SecurityConfig(serviceConfig, users, null, null, null, null);

			config.authenticationEventPublisher(events).publishAuthenticationFailure(new StaffOnlyRefusal(),
					new UsernamePasswordAuthenticationToken("customer", "right"));

			verify(events).publishEvent(org.mockito.ArgumentMatchers.isA(
					org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent.class));
		}

		@Test
		void aCustomerWithAWrongPasswordGetsAnOrdinaryFailureAndTheGateIsNeverAsked() {
			signsInWith("customer", "acme", "right");

			assertThatThrownBy(() -> provider.authenticate(new UsernamePasswordAuthenticationToken("customer", "wrong")))
					.isInstanceOf(BadCredentialsException.class).isNotInstanceOf(StaffOnlyRefusal.class);
			verify(participantService, never()).get(any());
		}
	}
}
