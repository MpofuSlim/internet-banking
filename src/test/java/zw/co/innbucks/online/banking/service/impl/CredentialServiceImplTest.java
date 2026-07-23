package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.model.Credential;
import zw.co.innbucks.online.banking.repository.CredentialRepository;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CredentialServiceImplTest {

	private static final int MAX_LOGIN_ATTEMPTS = 3;

	@Mock
	private CredentialRepository repository;

	@Mock
	private BCryptPasswordEncoder bCryptPasswordEncoder;

	@Mock
	private AuditEventPublisher auditEventPublisher;

	private CredentialServiceImpl service;

	@BeforeEach
	void setUp() {

		service = new CredentialServiceImpl(repository, bCryptPasswordEncoder, auditEventPublisher);
		ReflectionTestUtils.setField(service, "maxLoginAttempts", MAX_LOGIN_ATTEMPTS);
	}

	private Credential credential(int loginAttempts, boolean locked) {

		Credential credential = Credential.builder()
				.username("john.doe")
				.password("hashed")
				.locked(locked)
				.active(true)
				.loginAttempts(loginAttempts)
				.build();
		credential.setId("credential-1");

		when(repository.saveAndFlush(any(Credential.class))).thenAnswer(i -> i.getArgument(0));
		return credential;
	}

	private AuditEvent published() {

		var captor = ArgumentCaptor.forClass(AuditEvent.class);
		verify(auditEventPublisher).publish(captor.capture());
		return captor.getValue();
	}

	@Test
	@DisplayName("the attempt that trips the limit records ACCOUNT_LOCKED")
	void recordsTheLockout() {

		var credential = credential(MAX_LOGIN_ATTEMPTS - 1, false);
		when(repository.findFirstByUsername("john.doe")).thenReturn(credential);
		when(repository.findById(anyString())).thenReturn(Optional.of(credential));

		service.incrementLoginAttempts("john.doe");

		assertThat(credential.isLocked()).isTrue();

		var event = published();
		assertThat(event.getAction()).isEqualTo(AuditAction.ACCOUNT_LOCKED);
		assertThat(event.getUsername()).isEqualTo("john.doe");
		assertThat(event.getDetails()).containsEntry("attemptCount", MAX_LOGIN_ATTEMPTS);
	}

	@Test
	@DisplayName("an attempt below the limit is a failed login, not a lockout")
	void doesNotRecordALockoutBelowTheLimit() {

		var credential = credential(0, false);
		when(repository.findFirstByUsername("john.doe")).thenReturn(credential);
		when(repository.findById(anyString())).thenReturn(Optional.of(credential));

		service.incrementLoginAttempts("john.doe");

		assertThat(credential.isLocked()).isFalse();
		verify(auditEventPublisher, never()).publish(any(AuditEvent.class));
	}

	@Test
	@DisplayName("an ALREADY-locked account failing again does not record a second lockout")
	void doesNotRecordARepeatLockout() {

		var credential = credential(MAX_LOGIN_ATTEMPTS + 2, true);
		when(repository.findFirstByUsername("john.doe")).thenReturn(credential);
		when(repository.findById(anyString())).thenReturn(Optional.of(credential));

		service.incrementLoginAttempts("john.doe");

		verify(auditEventPublisher, never()).publish(any(AuditEvent.class));
	}

	@Test
	@DisplayName("unlocking records ACCOUNT_UNLOCKED against the account that was unlocked")
	void recordsTheUnlock() {

		var credential = credential(MAX_LOGIN_ATTEMPTS, true);
		when(repository.findById("credential-1")).thenReturn(Optional.of(credential));

		service.unlockCredential("credential-1");

		assertThat(credential.isLocked()).isFalse();
		assertThat(credential.getLoginAttempts()).isZero();

		var event = published();
		assertThat(event.getAction()).isEqualTo(AuditAction.ACCOUNT_UNLOCKED);
		assertThat(event.getResourceId()).isEqualTo("credential-1");
		assertThat(event.getDetails()).containsEntry("unlockedUsername", "john.doe");
	}

	@Test
	@DisplayName("a login attempt against an unknown username records nothing here")
	void unknownUsernameIsANoOp() {

		when(repository.findFirstByUsername("ghost")).thenReturn(null);

		service.incrementLoginAttempts("ghost");

		verify(auditEventPublisher, never()).publish(any(AuditEvent.class));
	}

	@Test
	@DisplayName("a username in use (case-insensitively) is reported taken")
	void reportsTakenUsername() {

		when(repository.findFirstByUsernameIgnoreCase("john.doe")).thenReturn(Credential.builder().build());

		assertThat(service.isUsernameTaken("  john.doe  ")).isTrue();   // also proves it trims first
	}

	@Test
	@DisplayName("a free username is reported available")
	void reportsFreeUsername() {

		when(repository.findFirstByUsernameIgnoreCase("john.doe")).thenReturn(null);

		assertThat(service.isUsernameTaken("john.doe")).isFalse();
	}

	@Test
	@DisplayName("a blank username is never 'taken' and never hits the database")
	void blankUsernameIsNeverTaken() {

		assertThat(service.isUsernameTaken("   ")).isFalse();
		assertThat(service.isUsernameTaken(null)).isFalse();

		verify(repository, never()).findFirstByUsernameIgnoreCase(anyString());
	}
}
