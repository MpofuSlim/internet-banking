package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.OverdraftFacilityDetailsDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateClientDetailsDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateInvoiceDiscountingDto;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.model.InvoiceDiscountingFacility;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.repository.ApprovalTierRepository;
import zw.co.innbucks.online.banking.repository.ParticipantRepository;
import zw.co.innbucks.online.banking.repository.UserRepository;
import zw.co.innbucks.online.banking.service.OverdraftFacilityService;
import zw.co.innbucks.online.banking.support.InMemoryFacilityService;
import zw.co.innbucks.online.banking.support.MockSecurityContextExtension;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith({MockitoExtension.class, MockSecurityContextExtension.class})
class ParticipantServiceImplTest {

	@Mock private ParticipantRepository repository;
	@Mock private OverdraftFacilityService overdraftFacilityService;
	@Mock private ApprovalTierRepository approvalTierRepository;
	@Mock private UserRepository userRepository;
	@Mock private zw.co.innbucks.online.banking.repository.DebtorSupplierRepository debtorSupplierRepository;
	@Mock private zw.co.innbucks.online.banking.audit.AuditEventPublisher auditEventPublisher;
	@Mock private InvoiceFacilityNotifier facilityNotifier;
	@Spy private InMemoryFacilityService facilities = new InMemoryFacilityService();

	@InjectMocks
	private ParticipantServiceImpl service;

	@org.junit.jupiter.api.BeforeEach
	void listedByAnAnchor() {
		// Anchor-led: every supplier request below is for a corporate some anchor has listed; the one
		// test about an UNLISTED corporate overrides this.
		org.mockito.Mockito.lenient().when(debtorSupplierRepository.existsBySupplierParticipantId("client-1"))
				.thenReturn(true);
	}

	private Participant supplier() {
		var participant = new Participant();
		participant.setId("client-1");
		participant.setName("ABC Holdings");
		participant.setActive(true);
		return participant;
	}

	/**
	 * A supplier config request carrying the pricing every enabled supplier must have. There is no
	 * global rate fallback any more, so a request that enables a supplier without rates is refused —
	 * building requests through here keeps that requirement in one place instead of in every test.
	 */
	private static UpdateInvoiceDiscountingDto supplierRequest() {
		var request = new UpdateInvoiceDiscountingDto();
		request.setInvoiceDiscountingSupplierEnabled(true);
		request.setDiscountingDiscountRate(new BigDecimal("12.00"));
		request.setDiscountingFeeRate(new BigDecimal("2.50"));
		// ...and the OD (facility) account every enabled supplier must have (BR-1, option 3)
		request.setBankFacilityAccount("010060137450001");
		return request;
	}

	private static UpdateClientDetailsDto detailsRequest(Participant current, AuthType authType) {
		UpdateClientDetailsDto request = new UpdateClientDetailsDto();
		request.setName(current.getName());
		request.setEmail(current.getEmail());
		request.setAuthType(authType);
		request.setTwoFactorAuthEnabled(current.isTwoFactorAuthEnabled());
		return request;
	}

	// ─── BR-first supplier limit sync ────────────────────────────────────

	@Nested
	class UpdateInvoiceDiscountingConfig {

		/**
		 * REGRESSION GUARD — the guards throw core's CHECKED ValidationException after the setters have
		 * changed the managed facility row, and jakarta rolls back only on RuntimeException/Error. Without
		 * rollbackOn = Exception a refused save commits half of itself. Rollback is container behaviour, so
		 * the annotation that drives it is what a unit test can pin.
		 */
		@Test
		void aRefusedSaveRollsBackOnACheckedValidationException() throws NoSuchMethodException {
			var tx = ParticipantServiceImpl.class
					.getMethod("updateInvoiceDiscountingConfig", String.class, UpdateInvoiceDiscountingDto.class)
					.getAnnotation(jakarta.transaction.Transactional.class);

			assertThat(tx).as("method-level @Transactional must be present").isNotNull();
			assertThat(tx.rollbackOn())
					.as("must roll back on checked exceptions — core ValidationException extends Exception")
					.contains(Exception.class);
		}

		@Test
		void limitRequiresBankClientId() {

			var participant = supplier();
			var facility = facilities.of("client-1");
			when(repository.findById("client-1")).thenReturn(Optional.of(participant));

			var request = supplierRequest();
			request.setDiscountingSupplierLimit(new BigDecimal("100000"));
			request.setDiscountingSupplierLimitExpiry(LocalDate.of(2027, 12, 31));

			assertThatThrownBy(() -> service.updateInvoiceDiscountingConfig("client-1", request))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Client ID is required");

			// BR-first: nothing persists when the sync precondition fails
			assertThat(facilities.saved()).isEmpty();
		}

		@Test
		void brFailureBlocksTheEntireSave() {

			var participant = supplier();
			var facility = facilities.of("client-1");
			facility.setBankClientId("012216");
			when(repository.findById("client-1")).thenReturn(Optional.of(participant));
			when(overdraftFacilityService.syncSupplierLimit(any(Participant.class), any(InvoiceDiscountingFacility.class)))
					.thenThrow(new RuntimeException("BR unreachable"));

			var request = supplierRequest();
			request.setDiscountingSupplierLimit(new BigDecimal("100000"));
			request.setDiscountingSupplierLimitExpiry(LocalDate.of(2027, 12, 31));

			assertThatThrownBy(() -> service.updateInvoiceDiscountingConfig("client-1", request))
					.hasMessageContaining("BR unreachable");

			assertThat(facilities.saved()).isEmpty();
			// a limit the bank refused is never announced to the client
			verify(facilityNotifier, never()).facilityChanged(any(), any(), any());
			// the refused credit-limit change is recorded BEFORE the throw rolls the tx back
			verify(auditEventPublisher).publishFailure(
					org.mockito.ArgumentMatchers.eq(
							zw.co.innbucks.online.banking.domain.enums.AuditAction.INVOICE_DISCOUNTING_CONFIG_CHANGED),
					org.mockito.ArgumentMatchers.contains("BR unreachable"),
					org.mockito.ArgumentMatchers.any());
		}

		@Test
		void successfulSyncPersistsLimitAndBrIds() {

			var participant = supplier();
			var facility = facilities.of("client-1");
			facility.setBankClientId("012216");
			when(repository.findById("client-1")).thenReturn(Optional.of(participant));
			when(overdraftFacilityService.syncSupplierLimit(any(Participant.class), any(InvoiceDiscountingFacility.class)))
					.thenReturn(OverdraftFacilityDetailsDto.builder().limitId("123").limitRefNo("9").build());

			var request = supplierRequest();
			request.setDiscountingSupplierLimit(new BigDecimal("100000"));
			request.setDiscountingSupplierLimitExpiry(LocalDate.of(2027, 12, 31));

			service.updateInvoiceDiscountingConfig("client-1", request);

			assertThat(facility.getBankLimitId()).isEqualTo("123");
			assertThat(facility.getBankLimitRefNo()).isEqualTo("9");
			assertThat(facilities.saved()).containsExactly(facility);
			assertThat(facility.getSupplierLimit()).isEqualByComparingTo("100000");

			// who may borrow and how much changed — the applied change must leave an audit record
			verify(auditEventPublisher).publishSuccess(
					org.mockito.ArgumentMatchers.eq(
							zw.co.innbucks.online.banking.domain.enums.AuditAction.INVOICE_DISCOUNTING_CONFIG_CHANGED),
					org.mockito.ArgumentMatchers.eq("Participant"),
					org.mockito.ArgumentMatchers.eq("client-1"),
					org.mockito.ArgumentMatchers.any());

			// the client and the bank read back the terms now in force, against what was there before
			var before = org.mockito.ArgumentCaptor.forClass(InvoiceFacilityNotifier.FacilityTerms.class);
			var after = org.mockito.ArgumentCaptor.forClass(InvoiceFacilityNotifier.FacilityTerms.class);
			verify(facilityNotifier).facilityChanged(org.mockito.ArgumentMatchers.eq(participant),
					before.capture(), after.capture());
			assertThat(before.getValue().supplierEnabled()).isFalse();
			assertThat(after.getValue().supplierEnabled()).isTrue();
			assertThat(after.getValue().supplierLimit()).isEqualByComparingTo("100000");
		}

		/**
		 * A client nobody has configured has no facility row. Its first save must CREATE one keyed on the
		 * participant — and the participant row itself is never written: these fields no longer live there.
		 */
		@Test
		void firstSaveCreatesTheFacilityRowAndLeavesTheParticipantAlone() {

			when(repository.findById("client-1")).thenReturn(Optional.of(supplier()));

			var request = new UpdateInvoiceDiscountingDto();
			request.setInvoiceDiscountingDebtorEnabled(true);
			request.setDiscountingDebtorLimit(new BigDecimal("50000"));

			service.updateInvoiceDiscountingConfig("client-1", request);

			assertThat(facilities.saved()).hasSize(1);
			var created = facilities.saved().get(0);
			assertThat(created.getParticipantId()).isEqualTo("client-1");
			assertThat(created.isDebtorEnabled()).isTrue();
			assertThat(created.getDebtorLimit()).isEqualByComparingTo("50000");
			verify(repository, never()).saveAndFlush(any(Participant.class));
		}

		@Test
		void debtorOnlyChangeDoesNotTouchBr() {

			var participant = supplier();
			var facility = facilities.of("client-1");
			facility.setBankClientId("012216");
			facility.setSupplierEnabled(true);
			facility.setSupplierLimit(new BigDecimal("100000"));
			facility.setSupplierLimitExpiry(LocalDate.of(2027, 12, 31));
			facility.setBankLimitId("123"); // facility already registered
			when(repository.findById("client-1")).thenReturn(Optional.of(participant));

			var request = supplierRequest();
			request.setDiscountingSupplierLimit(new BigDecimal("100000")); // unchanged
			request.setDiscountingSupplierLimitExpiry(LocalDate.of(2027, 12, 31)); // unchanged
			request.setBankClientId("012216");                               // unchanged
			request.setInvoiceDiscountingDebtorEnabled(true);              // the only change

			service.updateInvoiceDiscountingConfig("client-1", request);

			verify(overdraftFacilityService, never()).syncSupplierLimit(any(Participant.class), any(InvoiceDiscountingFacility.class));
		}

		@Test
		void capturedBankClientIdTriggersResyncOfExistingLimit() {

			var participant = supplier();
			var facility = facilities.of("client-1");
			facility.setSupplierEnabled(true);
			facility.setSupplierLimit(new BigDecimal("100000"));
			facility.setSupplierLimitExpiry(LocalDate.of(2027, 12, 31));
			when(repository.findById(anyString())).thenReturn(Optional.of(participant));
			when(overdraftFacilityService.syncSupplierLimit(any(Participant.class), any(InvoiceDiscountingFacility.class)))
					.thenReturn(OverdraftFacilityDetailsDto.builder().limitId("55").limitRefNo("1").build());

			var request = supplierRequest();
			request.setDiscountingSupplierLimit(new BigDecimal("100000"));
			request.setDiscountingSupplierLimitExpiry(LocalDate.of(2027, 12, 31));
			request.setBankClientId("012216"); // newly captured — facility must now register in BR

			service.updateInvoiceDiscountingConfig("client-1", request);

			assertThat(facility.getBankClientId()).isEqualTo("012216");
			assertThat(facility.getBankLimitId()).isEqualTo("55");
		}

		@Test
		void expiryChangeTriggersResyncOfExistingLimit() {

			var participant = supplier();
			var facility = facilities.of("client-1");
			facility.setBankClientId("012216");
			facility.setSupplierEnabled(true);
			facility.setSupplierLimit(new BigDecimal("100000"));
			facility.setBankLimitId("123"); // facility already registered
			when(repository.findById("client-1")).thenReturn(Optional.of(participant));
			when(overdraftFacilityService.syncSupplierLimit(any(Participant.class), any(InvoiceDiscountingFacility.class)))
					.thenReturn(OverdraftFacilityDetailsDto.builder().limitId("123").build());

			var request = supplierRequest();
			request.setDiscountingSupplierLimit(new BigDecimal("100000")); // unchanged
			request.setBankClientId("012216");                             // unchanged
			request.setDiscountingSupplierLimitExpiry(LocalDate.of(2026, 12, 31)); // the only change

			service.updateInvoiceDiscountingConfig("client-1", request);

			// a facility expiry change must re-sync the limit to the bank
			verify(overdraftFacilityService).syncSupplierLimit(any(Participant.class), any(InvoiceDiscountingFacility.class));
			assertThat(facility.getSupplierLimitExpiry()).isEqualTo(LocalDate.of(2026, 12, 31));
		}

		@Test
		void enablingSupplierWithoutExpiryIsRejected() {

			var participant = supplier();
			var facility = facilities.of("client-1");
			facility.setBankClientId("012216");
			when(repository.findById("client-1")).thenReturn(Optional.of(participant));

			var request = new UpdateInvoiceDiscountingDto();
			request.setInvoiceDiscountingSupplierEnabled(true);
			request.setDiscountingSupplierLimit(new BigDecimal("100000"));
			// no expiry supplied

			assertThatThrownBy(() -> service.updateInvoiceDiscountingConfig("client-1", request))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("expiry is required");

			// validation precedes the bank sync — nothing reaches BR and nothing persists
			verify(overdraftFacilityService, never()).syncSupplierLimit(any(Participant.class), any(InvoiceDiscountingFacility.class));
			assertThat(facilities.saved()).isEmpty();
		}

		@Test
		void enablingSupplierWithoutRatesIsRejected() {

			var participant = supplier();
			var facility = facilities.of("client-1");
			facility.setBankClientId("012216");
			when(repository.findById("client-1")).thenReturn(Optional.of(participant));

			// deliberately NOT supplierRequest() — this is the case that factory exists to prevent
			var request = new UpdateInvoiceDiscountingDto();
			request.setInvoiceDiscountingSupplierEnabled(true);
			request.setDiscountingSupplierLimit(new BigDecimal("100000"));
			request.setDiscountingSupplierLimitExpiry(LocalDate.of(2027, 12, 31));
			// no rates supplied, and there is no global fallback to cover for them

			assertThatThrownBy(() -> service.updateInvoiceDiscountingConfig("client-1", request))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Discount rate and fee rate are required");

			verify(overdraftFacilityService, never()).syncSupplierLimit(any(Participant.class), any(InvoiceDiscountingFacility.class));
			assertThat(facilities.saved()).isEmpty();
		}

		/**
		 * The facility account is what the disbursement raises the application on and pays OUT of.
		 * Without it the integration used to fall back to the settlement account — an OD paying into
		 * itself, the self-transfer that has never paid a supplier — so a supplier cannot be enabled
		 * without one. Checked on the RESULTING state like the expiry and rate guards.
		 */
		/**
		 * Anchor-led (Round 3): a corporate becomes a supplier because an anchor named it. Enabling one
		 * nobody lists would create a facility at the bank for a supplier who can never submit.
		 */
		@Test
		void enablingAnUnlistedSupplierIsRefused() {

			var participant = supplier();
			var facility = facilities.of("client-1");
			when(repository.findById("client-1")).thenReturn(Optional.of(participant));
			when(debtorSupplierRepository.existsBySupplierParticipantId("client-1")).thenReturn(false);

			var request = supplierRequest();
			request.setDiscountingSupplierLimitExpiry(LocalDate.of(2027, 12, 31));

			assertThatThrownBy(() -> service.updateInvoiceDiscountingConfig("client-1", request))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("not on any anchor's approved supplier list");
			org.mockito.Mockito.verify(overdraftFacilityService, org.mockito.Mockito.never())
					.syncSupplierLimit(any(Participant.class), any(InvoiceDiscountingFacility.class));
		}

		@Test
		void enablingSupplierWithoutFacilityAccountIsRejected() {

			var participant = supplier();
			var facility = facilities.of("client-1");
			facility.setBankClientId("012216");
			when(repository.findById("client-1")).thenReturn(Optional.of(participant));

			var request = supplierRequest();
			request.setBankFacilityAccount(null);
			request.setDiscountingSupplierLimitExpiry(LocalDate.of(2027, 12, 31));

			assertThatThrownBy(() -> service.updateInvoiceDiscountingConfig("client-1", request))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Facility account is required");

			assertThat(facilities.saved()).isEmpty();
		}

		/** A facility-account-only save is a real change: applied, audited, and NOT a BR resync. */
		@Test
		void facilityAccountOnlyChangeIsAppliedAndAudited() {

			var participant = supplier();
			var facility = facilities.of("client-1");
			facility.setSupplierEnabled(true);
			facility.setBankClientId("012216");
			facility.setBankLimitId("LIM-1");
			facility.setSupplierLimitExpiry(LocalDate.of(2027, 12, 31));
			facility.setDiscountRate(new BigDecimal("12.00"));
			facility.setFeeRate(new BigDecimal("2.50"));
			facility.setBankFacilityAccount("010060137450001");
			when(repository.findById("client-1")).thenReturn(Optional.of(participant));

			var request = supplierRequest();
			request.setDiscountingSupplierLimitExpiry(LocalDate.of(2027, 12, 31));
			request.setBankFacilityAccount("010060137450002");

			service.updateInvoiceDiscountingConfig("client-1", request);

			assertThat(facility.getBankFacilityAccount()).isEqualTo("010060137450002");
			verify(overdraftFacilityService, never()).syncSupplierLimit(any(Participant.class), any(InvoiceDiscountingFacility.class));
			@SuppressWarnings("unchecked")
			var details = (org.mockito.ArgumentCaptor<java.util.Map<String, Object>>)
					(org.mockito.ArgumentCaptor<?>) org.mockito.ArgumentCaptor.forClass(java.util.Map.class);
			verify(auditEventPublisher).publishSuccess(
					org.mockito.ArgumentMatchers.eq(zw.co.innbucks.online.banking.domain.enums.AuditAction.INVOICE_DISCOUNTING_CONFIG_CHANGED),
					org.mockito.ArgumentMatchers.eq("Participant"), org.mockito.ArgumentMatchers.eq("client-1"),
					details.capture());
			assertThat(String.valueOf(details.getValue().get("changes"))).contains("bankFacilityAccount");
		}

		@Test
		void feeRateAloneIsNotEnough() {

			var participant = supplier();
			var facility = facilities.of("client-1");
			facility.setBankClientId("012216");
			when(repository.findById("client-1")).thenReturn(Optional.of(participant));

			var request = new UpdateInvoiceDiscountingDto();
			request.setInvoiceDiscountingSupplierEnabled(true);
			request.setDiscountingSupplierLimit(new BigDecimal("100000"));
			request.setDiscountingSupplierLimitExpiry(LocalDate.of(2027, 12, 31));
			request.setDiscountingFeeRate(new BigDecimal("2.50")); // one of the two — still unpriceable

			assertThatThrownBy(() -> service.updateInvoiceDiscountingConfig("client-1", request))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Discount rate and fee rate are required");
		}

		/**
		 * The "No changes detected" trap. The method builds its own per-field change list and refuses an
		 * empty one, so a rate that is set but never diffed would make a rate-only save fail outright —
		 * and, because the audit details are built from that same list, would leave no record either.
		 */
		@Test
		void rateOnlyChangeIsAppliedAndAudited() {

			var participant = supplier();
			var facility = facilities.of("client-1");
			facility.setBankClientId("012216");
			facility.setSupplierEnabled(true);
			facility.setSupplierLimit(new BigDecimal("100000"));
			facility.setSupplierLimitExpiry(LocalDate.of(2027, 12, 31));
			facility.setDiscountRate(new BigDecimal("12.00"));
			facility.setFeeRate(new BigDecimal("2.50"));
			facility.setBankLimitId("123"); // facility already registered
			when(repository.findById("client-1")).thenReturn(Optional.of(participant));

			var request = supplierRequest();
			request.setDiscountingSupplierLimit(new BigDecimal("100000"));         // unchanged
			request.setDiscountingSupplierLimitExpiry(LocalDate.of(2027, 12, 31)); // unchanged
			request.setBankClientId("012216");                                     // unchanged
			request.setDiscountingDiscountRate(new BigDecimal("15.00"));           // the only change

			service.updateInvoiceDiscountingConfig("client-1", request);

			assertThat(facility.getDiscountRate()).isEqualByComparingTo("15.00");
			assertThat(facility.getFeeRate()).isEqualByComparingTo("2.50");

			// re-pricing a supplier is a credit decision — it must leave a record naming the change
			var details = org.mockito.ArgumentCaptor.forClass(java.util.Map.class);
			verify(auditEventPublisher).publishSuccess(
					org.mockito.ArgumentMatchers.eq(
							zw.co.innbucks.online.banking.domain.enums.AuditAction.INVOICE_DISCOUNTING_CONFIG_CHANGED),
					org.mockito.ArgumentMatchers.eq("Participant"),
					org.mockito.ArgumentMatchers.eq("client-1"),
					details.capture());
			assertThat(String.valueOf(details.getValue().get("changes")))
					.contains("discountingDiscountRate")
					.contains("12.00")
					.contains("15.00");
		}

		/**
		 * Pins a DELIBERATE gap, not an accident: BR is not sent a rate today, so a rate change must not
		 * re-drive the limit sync. When BR starts accepting one (open question with the bank), this test
		 * is the thing that forces the change to be made consciously — update it and the trigger together.
		 */
		@Test
		void rateOnlyChangeDoesNotResyncBr() {

			var participant = supplier();
			var facility = facilities.of("client-1");
			facility.setBankClientId("012216");
			facility.setSupplierEnabled(true);
			facility.setSupplierLimit(new BigDecimal("100000"));
			facility.setSupplierLimitExpiry(LocalDate.of(2027, 12, 31));
			facility.setDiscountRate(new BigDecimal("12.00"));
			facility.setFeeRate(new BigDecimal("2.50"));
			facility.setBankLimitId("123");
			when(repository.findById("client-1")).thenReturn(Optional.of(participant));

			var request = supplierRequest();
			request.setDiscountingSupplierLimit(new BigDecimal("100000"));
			request.setDiscountingSupplierLimitExpiry(LocalDate.of(2027, 12, 31));
			request.setBankClientId("012216");
			request.setDiscountingFeeRate(new BigDecimal("3.00")); // the only change

			service.updateInvoiceDiscountingConfig("client-1", request);

			verify(overdraftFacilityService, never()).syncSupplierLimit(any(Participant.class), any(InvoiceDiscountingFacility.class));
		}
	}

	@Nested
	@DisplayName("updateClientDetails() — TIERED flip guard")
	class TieredFlipGuard {

		// REGRESSION: flipping a client to TIERED with zero tiers configured used
		// to succeed — after which EVERY initiation for the client failed with "Approval tiers
		// not configured" (a one-click payment outage). The flip must be rejected until tiers exist.
		@Test
		void flipToTieredWithoutTiersIsRejected() {
			Participant participant = TestFixtures.participant(AuthType.BASIC);
			when(repository.findById(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(participant));
			when(approvalTierRepository.existsByParticipantId(TestFixtures.PARTICIPANT_ID)).thenReturn(false);

			UpdateClientDetailsDto request = detailsRequest(participant, AuthType.TIERED);

			assertThatThrownBy(() -> service.updateClientDetails(TestFixtures.PARTICIPANT_ID, request))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Configure approval levels");

			assertThat(participant.getAuthType()).isEqualTo(AuthType.BASIC);   // unchanged
			verify(repository, never()).saveAndFlush(any(Participant.class));
		}

		@Test
		void flipToTieredWithTiersConfiguredSucceeds() {
			Participant participant = TestFixtures.participant(AuthType.BASIC);
			when(repository.findById(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(participant));
			when(approvalTierRepository.existsByParticipantId(TestFixtures.PARTICIPANT_ID)).thenReturn(true);
			when(repository.saveAndFlush(any(Participant.class))).thenAnswer(i -> i.getArgument(0));

			UpdateClientDetailsDto request = detailsRequest(participant, AuthType.TIERED);
			Participant result = service.updateClientDetails(TestFixtures.PARTICIPANT_ID, request);

			assertThat(result.getAuthType()).isEqualTo(AuthType.TIERED);
		}

		// The guard only fires on a CHANGE to TIERED — a client already on TIERED keeps
		// updating other details without re-probing tier config.
		@Test
		void alreadyTieredClientUpdatesOtherDetailsWithoutGuard() {
			Participant participant = TestFixtures.participant(AuthType.TIERED);
			when(repository.findById(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(participant));
			when(repository.saveAndFlush(any(Participant.class))).thenAnswer(i -> i.getArgument(0));

			UpdateClientDetailsDto request = detailsRequest(participant, AuthType.TIERED);
			request.setEmail("new-finance@acme.example");

			Participant result = service.updateClientDetails(TestFixtures.PARTICIPANT_ID, request);

			assertThat(result.getEmail()).isEqualTo("new-finance@acme.example");
			verify(approvalTierRepository, never()).existsByParticipantId(anyString());
		}

		// Moving AWAY from TIERED is deliberately unguarded — in-flight actions carry their
		// auth-type snapshot and complete under TIERED rules regardless.
		@Test
		void flipAwayFromTieredIsAllowed() {
			Participant participant = TestFixtures.participant(AuthType.TIERED);
			when(repository.findById(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(participant));
			when(repository.saveAndFlush(any(Participant.class))).thenAnswer(i -> i.getArgument(0));

			UpdateClientDetailsDto request = detailsRequest(participant, AuthType.EXTENDED);
			Participant result = service.updateClientDetails(TestFixtures.PARTICIPANT_ID, request);

			assertThat(result.getAuthType()).isEqualTo(AuthType.EXTENDED);
			verify(approvalTierRepository, never()).existsByParticipantId(anyString());
		}
	}

	@Nested
	@DisplayName("updateClientDetails() — individual login-user email sync")
	class IndividualEmailSync {

		// REGRESSION: correcting an individual's email on the Basic information card updated only
		// the participant row. Password-reset links and 2FA codes go to the USER's email, so the
		// corrected address was cosmetic — every security email kept going to the old one.
		@Test
		void individualEmailChangeAlsoUpdatesLoginUser() {
			Participant participant = TestFixtures.participant(AuthType.SIMPLE);
			participant.setParticipantType(ParticipantType.INDIVIDUAL);
			participant.setEmail("old-typo@yahoo");
			User user = TestFixtures.user();
			user.setEmail("old-typo@yahoo");
			when(repository.findById(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(participant));
			when(userRepository.findAllByParticipantId(TestFixtures.PARTICIPANT_ID)).thenReturn(List.of(user));
			when(repository.saveAndFlush(any(Participant.class))).thenAnswer(i -> i.getArgument(0));

			UpdateClientDetailsDto request = detailsRequest(participant, AuthType.SIMPLE);
			request.setEmail("corrected@yahoo.com");

			Participant result = service.updateClientDetails(TestFixtures.PARTICIPANT_ID, request);

			assertThat(result.getEmail()).isEqualTo("corrected@yahoo.com");
			assertThat(user.getEmail()).isEqualTo("corrected@yahoo.com");
			verify(userRepository).saveAndFlush(user);
		}

		// Corporate users are people with their own personal emails — the company contact address
		// changing must never rename them.
		@Test
		void corporateEmailChangeLeavesUsersUntouched() {
			Participant participant = TestFixtures.participant(AuthType.BASIC);
			participant.setParticipantType(ParticipantType.CORPORATE);
			participant.setEmail("finance@acme.example");
			when(repository.findById(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(participant));
			when(repository.saveAndFlush(any(Participant.class))).thenAnswer(i -> i.getArgument(0));

			UpdateClientDetailsDto request = detailsRequest(participant, AuthType.BASIC);
			request.setEmail("new-finance@acme.example");

			service.updateClientDetails(TestFixtures.PARTICIPANT_ID, request);

			verify(userRepository, never()).findAllByParticipantId(anyString());
			verify(userRepository, never()).saveAndFlush(any(User.class));
		}

		// The sync rides the email-change branch only — an individual updating other details must
		// not touch the user row at all.
		@Test
		void individualUpdateWithoutEmailChangeDoesNotTouchUser() {
			Participant participant = TestFixtures.participant(AuthType.SIMPLE);
			participant.setParticipantType(ParticipantType.INDIVIDUAL);
			participant.setEmail("same@yahoo.com");
			when(repository.findById(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(participant));
			when(repository.saveAndFlush(any(Participant.class))).thenAnswer(i -> i.getArgument(0));

			UpdateClientDetailsDto request = detailsRequest(participant, AuthType.SIMPLE);
			request.setName("Renamed Person");

			service.updateClientDetails(TestFixtures.PARTICIPANT_ID, request);

			verify(userRepository, never()).findAllByParticipantId(anyString());
			verify(userRepository, never()).saveAndFlush(any(User.class));
		}
	}

	@Nested
	@DisplayName("Read-only and status queries")
	class ReadOnlyQueries {

		@Test
		void changeActiveStatusPersistsFlag() {
			Participant participant = supplier();
			when(repository.findById("client-1")).thenReturn(Optional.of(participant));
			when(repository.saveAndFlush(any(Participant.class))).thenAnswer(i -> i.getArgument(0));

			Participant result = service.changeActiveStatus("client-1", false);

			assertThat(result.isActive()).isFalse();
			verify(repository).saveAndFlush(participant);
		}

		@Test
		void countParticipantsByTypeDelegatesToRepository() {
			when(repository.countAllByParticipantType(ParticipantType.CORPORATE)).thenReturn(7L);
			assertThat(service.countParticipantsByType(ParticipantType.CORPORATE)).isEqualTo(7L);
		}

		@Test
		void getParticipantsReturnsAll() {
			var all = java.util.List.of(supplier());
			when(repository.findAll()).thenReturn(all);
			assertThat(service.getParticipants()).isEqualTo(all);
		}

		@Test
		void getParticipantsByTypeDelegates() {
			var corporates = java.util.List.of(supplier());
			when(repository.findAllByParticipantType(ParticipantType.CORPORATE)).thenReturn(corporates);
			assertThat(service.getParticipantsByType(ParticipantType.CORPORATE)).isEqualTo(corporates);
		}

		@Test
		void getEnabledDebtorsAndSuppliersDelegate() {
			var debtors = java.util.List.of(supplier());
			var suppliers = java.util.List.of(supplier());
			when(repository.findEnabledDebtors()).thenReturn(debtors);
			when(repository.findEnabledSuppliers()).thenReturn(suppliers);

			assertThat(service.getEnabledDebtors()).isEqualTo(debtors);
			assertThat(service.getEnabledSuppliers()).isEqualTo(suppliers);
		}

		@Test
		void getEnabledDebtorsForClientExcludesSelf() {
			var debtors = java.util.List.of(supplier());
			when(repository.findEnabledDebtorsExcluding("client-1"))
					.thenReturn(debtors);
			assertThat(service.getEnabledDebtorsForClient("client-1")).isEqualTo(debtors);
		}

		@Test
		void enabledSuppliersPageUsesSearchWhenTextPresent() {
			var pageable = org.springframework.data.domain.PageRequest.of(0, 10);
			org.springframework.data.domain.Page<Participant> page =
					new org.springframework.data.domain.PageImpl<>(java.util.List.of(supplier()));
			when(repository.searchSuppliers(anyString(), any())).thenReturn(page);

			assertThat(service.getEnabledSuppliers("abc", pageable)).isEqualTo(page);
			verify(repository).searchSuppliers(anyString(), any());
		}

		@Test
		void enabledSuppliersPageListsAllWhenSearchBlank() {
			var pageable = org.springframework.data.domain.PageRequest.of(0, 10);
			org.springframework.data.domain.Page<Participant> page =
					new org.springframework.data.domain.PageImpl<>(java.util.List.of(supplier()));
			when(repository.findEnabledSuppliers(any(org.springframework.data.domain.Pageable.class))).thenReturn(page);

			assertThat(service.getEnabledSuppliers("  ", pageable)).isEqualTo(page);
			verify(repository).findEnabledSuppliers(any(org.springframework.data.domain.Pageable.class));
		}

		@Test
		void enabledDebtorsPageUsesSearchWhenTextPresent() {
			var pageable = org.springframework.data.domain.PageRequest.of(0, 10);
			org.springframework.data.domain.Page<Participant> page =
					new org.springframework.data.domain.PageImpl<>(java.util.List.of(supplier()));
			when(repository.searchDebtors(anyString(), any())).thenReturn(page);

			assertThat(service.getEnabledDebtors("xyz", pageable)).isEqualTo(page);
			verify(repository).searchDebtors(anyString(), any());
		}

		@Test
		void enabledDebtorsPageListsAllWhenSearchBlank() {
			var pageable = org.springframework.data.domain.PageRequest.of(0, 10);
			org.springframework.data.domain.Page<Participant> page =
					new org.springframework.data.domain.PageImpl<>(java.util.List.of(supplier()));
			when(repository.findEnabledDebtors(any(org.springframework.data.domain.Pageable.class))).thenReturn(page);

			assertThat(service.getEnabledDebtors("", pageable)).isEqualTo(page);
			verify(repository).findEnabledDebtors(any(org.springframework.data.domain.Pageable.class));
		}

		@Test
		void getParticipantsByTypePagedDelegates() {
			var pageable = org.springframework.data.domain.PageRequest.of(0, 10);
			org.springframework.data.domain.Page<Participant> page =
					new org.springframework.data.domain.PageImpl<>(java.util.List.of(supplier()));
			when(repository.findAllByParticipantType(ParticipantType.CORPORATE, pageable)).thenReturn(page);
			assertThat(service.getParticipantsByType(ParticipantType.CORPORATE, pageable)).isEqualTo(page);
		}

		@Test
		void getParticipantsByTypeAndNameDelegates() {
			var pageable = org.springframework.data.domain.PageRequest.of(0, 10);
			org.springframework.data.domain.Page<Participant> page =
					new org.springframework.data.domain.PageImpl<>(java.util.List.of(supplier()));
			when(repository.findAllByParticipantTypeAndNameContainingIgnoreCase(ParticipantType.CORPORATE, "abc", pageable))
					.thenReturn(page);
			assertThat(service.getParticipantsByTypeAndName(ParticipantType.CORPORATE, "abc", pageable)).isEqualTo(page);
		}

		@Test
		void findByIdAndValidateReturnsActiveParticipant() throws ValidationException {
			Participant participant = supplier();
			when(repository.findById("client-1")).thenReturn(Optional.of(participant));
			assertThat(service.findByIdAndValidate("client-1")).isSameAs(participant);
		}

		@Test
		void findByIdAndValidateUnknownIdThrows() {
			when(repository.findById("nope")).thenReturn(Optional.empty());
			assertThatThrownBy(() -> service.findByIdAndValidate("nope"))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Unknown participant id");
		}

		@Test
		void findByIdAndValidateInactiveParticipantThrows() {
			Participant participant = supplier();
			participant.setActive(false);
			when(repository.findById("client-1")).thenReturn(Optional.of(participant));
			assertThatThrownBy(() -> service.findByIdAndValidate("client-1"))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("not active");
		}
	}
}
