package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.rest.client.MessengerClient;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.enums.TokenDeliveryChannel;
import zw.co.innbucks.online.banking.domain.model.AuthToken;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.repository.TokenRepository;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.support.MockSecurityContextExtension;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith({MockitoExtension.class, MockSecurityContextExtension.class})
class TokenServiceImplTest {

	@Mock private ServiceConfig serviceConfig;
	@Mock private TokenRepository tokenRepository;
	@Mock private NotificationService notificationService;
	@Mock private MessengerClient messengerClient;
	@Mock private BCryptPasswordEncoder passwordEncoder;
	@Mock private Environment environment;
	@Mock private AuditEventPublisher auditEventPublisher;

	private TokenServiceImpl service;

	@BeforeEach
	void setUp() {
		service = new TokenServiceImpl(serviceConfig, tokenRepository, notificationService, messengerClient,
				passwordEncoder, environment, auditEventPublisher);
	}

	private QueuedAction queuedAction(Action action, boolean twoFactorEnabled) {
		QueuedAction qa = QueuedAction.builder()
				.action(action)
				.status(ActionStatus.PENDING)
				.createdBy(TestFixtures.USER_ID)
				.clientId(TestFixtures.PARTICIPANT_ID)
				.resourceId("res-1")
				.twoFactorAuthEnabled(twoFactorEnabled)
				.build();
		qa.setId("action-12345");
		return qa;
	}

	private AuthToken storedToken(String hashedValue, int verifyAttempts, LocalDateTime expiry) {
		AuthToken t = AuthToken.builder()
				.token(hashedValue)
				.userId(TestFixtures.USER_ID)
				.actionId("action-12345")
				.reference("REF001")
				.expiryDate(expiry)
				.verifyAttempts(verifyAttempts)
				.deliveryChannel(TokenDeliveryChannel.EMAIL)
				.build();
		t.setId("auth-token-1");
		return t;
	}

	@Nested
	@DisplayName("generateAndSaveToken() — channel selection + 2FA gating")
	class Generate {

		@Test
		void twoFactorDisabledSkipsNotifications() {
			QueuedAction qa = queuedAction(Action.TRANSACTION, false);
			when(serviceConfig.getDefaultTokenExpiry()).thenReturn(10L);
			when(tokenRepository.saveAndFlush(any(AuthToken.class))).thenAnswer(i -> i.getArgument(0));

			AuthToken result = service.generateAndSaveToken(qa, TokenDeliveryChannel.EMAIL, 0);

			assertThat(result.getToken()).isNull();
			verifyNoInteractions(notificationService, messengerClient, passwordEncoder);
		}

		@Test
		void transactionActionOverEmailSendsEmail() {
			QueuedAction qa = queuedAction(Action.TRANSACTION, true);
			when(serviceConfig.getDefaultTokenExpiry()).thenReturn(10L);
			when(environment.getActiveProfiles()).thenReturn(new String[]{"test"});
			when(passwordEncoder.encode(anyString())).thenReturn("hashed");
			when(tokenRepository.saveAndFlush(any(AuthToken.class))).thenAnswer(i -> i.getArgument(0));

			service.generateAndSaveToken(qa, TokenDeliveryChannel.EMAIL, 0);

			verify(notificationService, times(1))
					.sendEmail(any(String[].class), anyString(), anyString(), any(Boolean.class));
			verifyNoInteractions(messengerClient);
		}

		@Test
		void authActionOverSmsSendsSms() {
			QueuedAction qa = queuedAction(Action.AUTH, true);
			when(serviceConfig.getDefaultTokenExpiry()).thenReturn(10L);
			when(environment.getActiveProfiles()).thenReturn(new String[]{"test"});
			when(passwordEncoder.encode(anyString())).thenReturn("hashed");
			when(tokenRepository.saveAndFlush(any(AuthToken.class))).thenAnswer(i -> i.getArgument(0));

			service.generateAndSaveToken(qa, TokenDeliveryChannel.SMS, 0);

			verify(messengerClient, times(1)).sendNotification(any());
			verifyNoInteractions(notificationService);
		}

		// P1-4: these actions previously had NO delivery arm — a 2FA-enabled participant got a
		// bcrypt-saved token that was never emailed/SMSed, leaving the order/request unapprovable.
		// Each must now deliver over its channel like TRANSACTION does.
		@ParameterizedTest
		@EnumSource(value = Action.class,
				names = {"STANDING_ORDER", "ADD_CLIENT_ACCOUNT", "REMOVE_CLIENT_ACCOUNT", "ZIMRA_REGISTRATION",
						"BANK_TAX_PAYMENT"})
		void newlyWiredActionsDeliverOverEmail(Action action) {
			QueuedAction qa = queuedAction(action, true);
			when(serviceConfig.getDefaultTokenExpiry()).thenReturn(10L);
			when(environment.getActiveProfiles()).thenReturn(new String[]{"test"});
			when(passwordEncoder.encode(anyString())).thenReturn("hashed");
			when(tokenRepository.saveAndFlush(any(AuthToken.class))).thenAnswer(i -> i.getArgument(0));

			service.generateAndSaveToken(qa, TokenDeliveryChannel.EMAIL, 0);

			verify(notificationService, times(1))
					.sendEmail(any(String[].class), anyString(), anyString(), any(Boolean.class));
		}
	}

	@Nested
	@DisplayName("verifyAndValidateActionToken()")
	class Verify {

		@Test
		void missingTokenThrows() {
			ActionApprovalRequest req = ActionApprovalRequest.builder()
					.actionId("action-12345").reference("REF001").token("123456")
					.status(ApprovalStatus.APPROVED).build();

			when(tokenRepository.findFirstByActionIdAndUserIdAndReference("action-12345",
					TestFixtures.USER_ID, "REF001")).thenReturn(Optional.empty());

			assertThatThrownBy(() -> service.verifyAndValidateActionToken(req))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("invalid or expired");
		}

		@Test
		void expiredTokenThrows() {
			ActionApprovalRequest req = ActionApprovalRequest.builder()
					.actionId("action-12345").reference("REF001").token("123456")
					.status(ApprovalStatus.APPROVED).build();
			AuthToken stored = storedToken("hashed", 0, LocalDateTime.now().minusMinutes(5));

			when(tokenRepository.findFirstByActionIdAndUserIdAndReference(anyString(), anyString(), anyString()))
					.thenReturn(Optional.of(stored));
			when(tokenRepository.saveAndFlush(stored)).thenReturn(stored);
			when(serviceConfig.getMaxTokenVerificationAttempts()).thenReturn(5);

			assertThatThrownBy(() -> service.verifyAndValidateActionToken(req))
					.isInstanceOf(ValidationException.class);
		}

		@Test
		void exceededVerifyAttemptsThrows() {
			ActionApprovalRequest req = ActionApprovalRequest.builder()
					.actionId("action-12345").reference("REF001").token("123456")
					.status(ApprovalStatus.APPROVED).build();
			AuthToken stored = storedToken("hashed", 5, LocalDateTime.now().plusMinutes(10));

			when(tokenRepository.findFirstByActionIdAndUserIdAndReference(anyString(), anyString(), anyString()))
					.thenReturn(Optional.of(stored));
			when(tokenRepository.saveAndFlush(stored)).thenReturn(stored);
			when(serviceConfig.getMaxTokenVerificationAttempts()).thenReturn(5);

			assertThatThrownBy(() -> service.verifyAndValidateActionToken(req))
					.isInstanceOf(ValidationException.class);
		}

		@Test
		void mismatchedTokenThrows() {
			ActionApprovalRequest req = ActionApprovalRequest.builder()
					.actionId("action-12345").reference("REF001").token("wrong")
					.status(ApprovalStatus.APPROVED).build();
			AuthToken stored = storedToken("hashed", 0, LocalDateTime.now().plusMinutes(10));

			when(tokenRepository.findFirstByActionIdAndUserIdAndReference(anyString(), anyString(), anyString()))
					.thenReturn(Optional.of(stored));
			when(tokenRepository.saveAndFlush(stored)).thenReturn(stored);
			when(serviceConfig.getMaxTokenVerificationAttempts()).thenReturn(5);
			when(passwordEncoder.matches("wrong", "hashed")).thenReturn(false);

			assertThatThrownBy(() -> service.verifyAndValidateActionToken(req))
					.isInstanceOf(ValidationException.class);
		}

		@Test
		void matchingTokenIsInvalidated() {
			ActionApprovalRequest req = ActionApprovalRequest.builder()
					.actionId("action-12345").reference("REF001").token("123456")
					.status(ApprovalStatus.APPROVED).build();
			AuthToken stored = storedToken("hashed", 0, LocalDateTime.now().plusMinutes(10));

			when(tokenRepository.findFirstByActionIdAndUserIdAndReference(anyString(), anyString(), anyString()))
					.thenReturn(Optional.of(stored));
			when(tokenRepository.saveAndFlush(stored)).thenReturn(stored);
			when(serviceConfig.getMaxTokenVerificationAttempts()).thenReturn(5);
			when(passwordEncoder.matches("123456", "hashed")).thenReturn(true);

			service.verifyAndValidateActionToken(req);

			verify(tokenRepository, times(1)).deleteById(stored.getId());
		}
	}

	@Nested
	@DisplayName("getAndValidateToken() (actionId + reference)")
	class GetAndValidate {

		@Test
		void missingTokenThrows() {
			when(tokenRepository.findFirstByActionIdAndReference("action-1", "REF")).thenReturn(null);
			assertThatThrownBy(() -> service.getAndValidateToken("action-1", "REF"))
					.isInstanceOf(ValidationException.class);
		}

		@Test
		void existingTokenIsReturned() {
			AuthToken stored = storedToken("hashed", 0, LocalDateTime.now().plusMinutes(10));
			when(tokenRepository.findFirstByActionIdAndReference("action-12345", "REF001"))
					.thenReturn(stored);

			assertThat(service.getAndValidateToken("action-12345", "REF001")).isSameAs(stored);
		}
	}

	@Nested
	@DisplayName("audit trail — MFA events")
	class Audit {

		private AuditEvent published() {
			var captor = ArgumentCaptor.forClass(AuditEvent.class);
			verify(auditEventPublisher).publish(captor.capture());
			return captor.getValue();
		}

		@Test
		@DisplayName("a 2FA token being sent records MFA_REQUESTED — never the code itself")
		void generatingATokenRecordsMfaRequested() {
			QueuedAction qa = queuedAction(Action.TRANSACTION, true);
			when(serviceConfig.getDefaultTokenExpiry()).thenReturn(10L);
			when(environment.getActiveProfiles()).thenReturn(new String[]{"test"});
			when(passwordEncoder.encode(anyString())).thenReturn("hashed");
			when(tokenRepository.saveAndFlush(any(AuthToken.class))).thenAnswer(i -> i.getArgument(0));

			service.generateAndSaveToken(qa, TokenDeliveryChannel.EMAIL, 0);

			AuditEvent event = published();
			assertThat(event.getAction()).isEqualTo(AuditAction.MFA_REQUESTED);
			assertThat(event.getResourceId()).isEqualTo("action-12345");
			assertThat(event.getDetails()).containsEntry("deliveryChannel", TokenDeliveryChannel.EMAIL);
			assertThat(event.getDetails().values()).doesNotContain("hashed");
		}

		@Test
		@DisplayName("no 2FA on the action means no MFA record")
		void twoFactorDisabledRecordsNothing() {
			QueuedAction qa = queuedAction(Action.TRANSACTION, false);
			when(serviceConfig.getDefaultTokenExpiry()).thenReturn(10L);
			when(tokenRepository.saveAndFlush(any(AuthToken.class))).thenAnswer(i -> i.getArgument(0));

			service.generateAndSaveToken(qa, TokenDeliveryChannel.EMAIL, 0);

			verifyNoInteractions(auditEventPublisher);
		}

		@Test
		@DisplayName("a correct code records MFA_VALIDATED")
		void matchingTokenRecordsMfaValidated() {
			ActionApprovalRequest req = ActionApprovalRequest.builder()
					.actionId("action-12345").reference("REF001").token("123456")
					.status(ApprovalStatus.APPROVED).build();
			AuthToken stored = storedToken("hashed", 0, LocalDateTime.now().plusMinutes(10));

			when(tokenRepository.findFirstByActionIdAndUserIdAndReference(anyString(), anyString(), anyString()))
					.thenReturn(Optional.of(stored));
			when(tokenRepository.saveAndFlush(stored)).thenReturn(stored);
			when(serviceConfig.getMaxTokenVerificationAttempts()).thenReturn(5);
			when(passwordEncoder.matches("123456", "hashed")).thenReturn(true);

			service.verifyAndValidateActionToken(req);

			verify(auditEventPublisher).publishSuccess(AuditAction.MFA_VALIDATED, "QueuedAction",
					"action-12345", null);
		}

		@Test
		@DisplayName("a wrong code records MFA_FAILED with the attempt count, and still throws")
		void mismatchedTokenRecordsMfaFailed() {
			ActionApprovalRequest req = ActionApprovalRequest.builder()
					.actionId("action-12345").reference("REF001").token("wrong")
					.status(ApprovalStatus.APPROVED).build();
			AuthToken stored = storedToken("hashed", 2, LocalDateTime.now().plusMinutes(10));

			when(tokenRepository.findFirstByActionIdAndUserIdAndReference(anyString(), anyString(), anyString()))
					.thenReturn(Optional.of(stored));
			when(tokenRepository.saveAndFlush(stored)).thenReturn(stored);
			when(serviceConfig.getMaxTokenVerificationAttempts()).thenReturn(5);
			when(passwordEncoder.matches("wrong", "hashed")).thenReturn(false);

			assertThatThrownBy(() -> service.verifyAndValidateActionToken(req))
					.isInstanceOf(ValidationException.class);

			AuditEvent event = published();
			assertThat(event.getAction()).isEqualTo(AuditAction.MFA_FAILED);
			assertThat(event.getResult()).isEqualTo(AuditResult.FAILURE);
			assertThat(event.getDetails()).containsEntry("attemptCount", 3);
		}

		@Test
		@DisplayName("an unknown token records MFA_FAILED even though there is no token to count attempts on")
		void unknownTokenRecordsMfaFailed() {
			ActionApprovalRequest req = ActionApprovalRequest.builder()
					.actionId("action-12345").reference("REF001").token("123456")
					.status(ApprovalStatus.APPROVED).build();

			when(tokenRepository.findFirstByActionIdAndUserIdAndReference(anyString(), anyString(), anyString()))
					.thenReturn(Optional.empty());

			assertThatThrownBy(() -> service.verifyAndValidateActionToken(req))
					.isInstanceOf(ValidationException.class);

			AuditEvent event = published();
			assertThat(event.getAction()).isEqualTo(AuditAction.MFA_FAILED);
			assertThat(event.getDetails()).doesNotContainKey("attemptCount");
		}
	}

	@Nested
	@DisplayName("deleteExpiredToken() / invalidateToken()")
	class LifecycleHelpers {

		@Test
		void deleteExpiredDelegates() {
			LocalDateTime cutoff = LocalDateTime.now();
			service.deleteExpiredToken(cutoff);
			verify(tokenRepository, times(1)).deleteTokenByExpiryDateBefore(cutoff);
		}

		@Test
		void invalidateTokenDeletesById() {
			AuthToken stored = storedToken("hashed", 0, LocalDateTime.now().plusMinutes(10));
			service.invalidateToken(stored);
			verify(tokenRepository, times(1)).deleteById(stored.getId());
		}
	}
}
