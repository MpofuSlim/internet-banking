package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.NotificationRecipients;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.enums.RecipientList;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.DebtorSupplier;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.repository.DebtorSupplierRepository;
import zw.co.innbucks.online.banking.repository.ParticipantRepository;
import zw.co.innbucks.online.banking.repository.UserRepository;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.impl.InvoiceFacilityNotifier.FacilityTerms;
import zw.co.innbucks.online.banking.support.MockSecurityContextExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith({MockitoExtension.class, MockSecurityContextExtension.class})
class InvoiceFacilityNotifierTest {

	private static final String BANK_TO = "creditoperations@innbucks.co.zw";
	private static final String BANK_CC = "businessbank@innbucks.co.zw";

	@Mock private UserRepository           userRepository;
	@Mock private ParticipantRepository    participantRepository;
	@Mock private DebtorSupplierRepository debtorSupplierRepository;
	@Mock private ClientFeatureService     clientFeatureService;
	@Mock private SystemSettingService     systemSettingService;
	@Mock private NotificationService      notificationService;
	@Mock private ServiceConfig            serviceConfig;

	private InvoiceFacilityNotifier notifier;

	private final Participant supplier = participant("supplier-1", "ABC Holdings");
	private final Participant anchor = participant("anchor-1", "Probrands");

	@BeforeEach
	void setUp() {
		notifier = new InvoiceFacilityNotifier(userRepository, participantRepository, debtorSupplierRepository,
				clientFeatureService, systemSettingService, notificationService, serviceConfig);
		lenient().when(serviceConfig.getOverdraftFacilityLimitCurrency()).thenReturn("USD");
		lenient().when(clientFeatureService.isEnabled(eq(ClientFeature.INVOICE_DISCOUNTING), any(Participant.class)))
				.thenReturn(true);
		lenient().when(systemSettingService.getRecipients(RecipientList.INVOICE_FACILITY_NOTIFICATION))
				.thenReturn(new NotificationRecipients(List.of(BANK_TO), List.of(BANK_CC)));
		lenient().when(userRepository.findUsersByParticipantIdAndPermission(anyString(),
				eq(SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION)))
				.thenAnswer(i -> List.of(user("approver@" + i.getArgument(0))));
	}

	private static Participant participant(String id, String name) {
		var participant = new Participant();
		participant.setId(id);
		participant.setName(name);
		participant.setActive(true);
		return participant;
	}

	private static User user(String email) {
		return User.builder().email(email).build();
	}

	private static final FacilityTerms ALL_OFF = new FacilityTerms(false, false, null, null, null, null, null);

	private static FacilityTerms supplierOn(String limit) {
		return new FacilityTerms(true, false, new BigDecimal(limit), LocalDate.of(2027, 12, 31),
				new BigDecimal("12.0000"), new BigDecimal("2.5000"), null);
	}

	/** The single client email: recipients, subject, body. */
	private String[] clientEmail(String[] recipients) {
		var to = ArgumentCaptor.forClass(String[].class);
		var subject = ArgumentCaptor.forClass(String.class);
		var body = ArgumentCaptor.forClass(String.class);
		verify(notificationService).sendEmail(to.capture(), subject.capture(), body.capture(), eq(true));
		assertThat(to.getValue()).containsExactly(recipients);
		return new String[]{subject.getValue(), body.getValue()};
	}

	private String bankEmailBody(String expectedSubject) {
		var body = ArgumentCaptor.forClass(String.class);
		verify(notificationService).sendEmail(eq(new String[]{BANK_TO}), eq(new String[]{BANK_CC}),
				eq(expectedSubject), body.capture(), eq(true));
		return body.getValue();
	}

	@Nested
	class FacilityChanged {

		@Test
		void enablingASupplierTellsItsApproversTheTermsAndWhoItCanSubmitAgainst() {

			var listing = DebtorSupplier.builder().debtorParticipantId("anchor-1").supplierParticipantId("supplier-1").build();
			when(debtorSupplierRepository.findAllBySupplierParticipantIdOrderByCreatedAsc("supplier-1"))
					.thenReturn(List.of(listing));
			when(participantRepository.findById("anchor-1")).thenReturn(Optional.of(anchor));

			notifier.facilityChanged(supplier, ALL_OFF, supplierOn("60000"));

			var email = clientEmail(new String[]{"approver@supplier-1"});
			assertThat(email[0]).isEqualTo("Invoice Discounting Enabled | ABC Holdings");
			assertThat(email[1])
					.contains("can now submit invoices for discounting against: Probrands")
					.contains("Facility Limit: USD 60,000.00")
					.contains("Facility Expiry: 31 Dec 2027")
					.contains("Discount Rate: 12.00 % per annum")
					.contains("Processing Fee: 2.50 %")
					.doesNotContain("(was")              // nothing was in force before
					.doesNotContain("Changed by");       // the officer's name is the bank's copy only

			assertThat(bankEmailBody("Invoice Discounting Enabled | ABC Holdings"))
					.contains("Facility Limit: USD 60,000.00")
					.contains("Changed by:");
		}

		@Test
		void aLimitChangeShowsWhatItWas() {

			notifier.facilityChanged(supplier, supplierOn("50000"), supplierOn("60000"));

			var email = clientEmail(new String[]{"approver@supplier-1"});
			assertThat(email[0]).isEqualTo("Invoice Discounting Facility Updated | ABC Holdings");
			assertThat(email[1])
					.contains("USD 60,000.00")
					.contains("(was USD 50,000.00)")
					.doesNotContain("can now submit");
			// an unchanged value carries no "(was ...)"
			assertThat(email[1]).containsOnlyOnce("(was");
		}

		@Test
		void disablingASupplierSaysNewInvoicesStop() {

			notifier.facilityChanged(supplier, supplierOn("60000"),
					new FacilityTerms(false, false, new BigDecimal("60000"), LocalDate.of(2027, 12, 31),
							new BigDecimal("12"), new BigDecimal("2.5"), null));

			var email = clientEmail(new String[]{"approver@supplier-1"});
			assertThat(email[0]).isEqualTo("Invoice Discounting Disabled | ABC Holdings");
			assertThat(email[1]).contains("can no longer submit new invoices").doesNotContain("Facility Limit");
		}

		@Test
		void enablingAnAnchorAlsoTellsItsConfirmersOnce() {

			when(userRepository.findUsersByParticipantIdAndPermission("anchor-1",
					SystemPermission.ROLE_CLIENT_CONFIRM_INVOICE))
					.thenReturn(List.of(user("confirmer@anchor-1"), user("approver@anchor-1")));

			notifier.facilityChanged(anchor, ALL_OFF,
					new FacilityTerms(false, true, null, null, null, null, new BigDecimal("20000")));

			var email = clientEmail(new String[]{"approver@anchor-1", "confirmer@anchor-1"});
			assertThat(email[0]).isEqualTo("Invoice Discounting Enabled | Probrands");
			assertThat(email[1])
					.contains("As an anchor")
					.contains("Anchor Limit: USD 20,000.00")
					.doesNotContain("As a supplier");
		}

		@Test
		void editingADormantSideSendsNothing() {

			notifier.facilityChanged(supplier, ALL_OFF,
					new FacilityTerms(false, false, new BigDecimal("1000"), null, null, null, null));

			verifyNoInteractions(notificationService);
		}

		/** 60000 and 60000.00 are the same limit; a scale-only difference (or a bank-id-only save) is silent. */
		@Test
		void anUnchangedLimitAtADifferentScaleSendsNothing() {

			notifier.facilityChanged(supplier, supplierOn("60000"), supplierOn("60000.00"));

			verifyNoInteractions(notificationService);
		}

		@Test
		void aClientWithTheFeatureOffIsNotEmailedButTheBankIs() {

			when(clientFeatureService.isEnabled(ClientFeature.INVOICE_DISCOUNTING, supplier)).thenReturn(false);

			notifier.facilityChanged(supplier, supplierOn("50000"), supplierOn("60000"));

			verify(notificationService, never()).sendEmail(any(String[].class), anyString(), anyString(), anyBoolean());
			assertThat(bankEmailBody("Invoice Discounting Facility Updated | ABC Holdings")).contains("(was USD 50,000.00)");
		}

		@Test
		void noBankListStillTellsTheClient() {

			when(systemSettingService.getRecipients(RecipientList.INVOICE_FACILITY_NOTIFICATION))
					.thenReturn(NotificationRecipients.NONE);

			notifier.facilityChanged(supplier, supplierOn("50000"), supplierOn("60000"));

			clientEmail(new String[]{"approver@supplier-1"});
			verify(notificationService, never()).sendEmail(any(String[].class), any(String[].class), anyString(),
					anyString(), anyBoolean());
		}

		/** A save that rolls back after this call must not have announced itself. */
		@Test
		void sendsOnlyOnceTheTransactionCommits() {

			TransactionSynchronizationManager.initSynchronization();
			try {
				notifier.facilityChanged(supplier, supplierOn("50000"), supplierOn("60000"));
				// nothing is read inside the caller's transaction, so nothing there can be marked rollback-only
				verifyNoInteractions(notificationService, userRepository, clientFeatureService, systemSettingService);

				TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);

				clientEmail(new String[]{"approver@supplier-1"});
			} finally {
				TransactionSynchronizationManager.clearSynchronization();
			}
		}

		@Test
		void aMailFailureNeverReachesTheCaller() {

			doThrow(new IllegalStateException("smtp down")).when(notificationService)
					.sendEmail(any(String[].class), anyString(), anyString(), anyBoolean());

			assertThatCode(() -> notifier.facilityChanged(supplier, supplierOn("50000"), supplierOn("60000")))
					.doesNotThrowAnyException();
			// the bank's copy still goes after the client send failed
			bankEmailBody("Invoice Discounting Facility Updated | ABC Holdings");
		}

		@Test
		void aRecipientLookupFailureNeverReachesTheCaller() {

			when(userRepository.findUsersByParticipantIdAndPermission(anyString(),
					eq(SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION)))
					.thenThrow(new IllegalStateException("lookup failed"));

			assertThatCode(() -> notifier.facilityChanged(supplier, supplierOn("50000"), supplierOn("60000")))
					.doesNotThrowAnyException();
		}
	}

	@Nested
	class ApprovedSupplierList {

		private final DebtorSupplier entry = DebtorSupplier.builder()
				.debtorParticipantId("anchor-1").supplierParticipantId("supplier-1")
				.suggestedDiscountRate(new BigDecimal("12.0000")).suggestedFeeRate(new BigDecimal("2.5000"))
				.build();

		@Test
		void linkingTellsTheAnchorItsOwnSuggestionAndNeverTellsTheSupplierThem() {

			notifier.supplierLinked(entry, anchor, supplier, false);

			var to = ArgumentCaptor.forClass(String[].class);
			var subject = ArgumentCaptor.forClass(String.class);
			var body = ArgumentCaptor.forClass(String.class);
			verify(notificationService, times(2)).sendEmail(to.capture(), subject.capture(), body.capture(), eq(true));

			assertThat(to.getAllValues().get(0)).containsExactly("approver@anchor-1");
			assertThat(subject.getAllValues().get(0)).isEqualTo("Supplier Added to Your Approved List | ABC Holdings");
			assertThat(body.getAllValues().get(0))
					.contains("ABC Holdings has been added to the approved supplier list of Probrands")
					.contains("Suggested Discount Rate: 12.00 % per annum")
					.contains("Suggested Processing Fee: 2.50 %");

			assertThat(to.getAllValues().get(1)).containsExactly("approver@supplier-1");
			assertThat(subject.getAllValues().get(1)).isEqualTo("Approved as a Supplier of Probrands");
			assertThat(body.getAllValues().get(1))
					.contains("once the bank has set up your invoice discounting facility")
					.doesNotContain("12.00")
					.doesNotContain("2.50");

			assertThat(bankEmailBody("Supplier Linked to Anchor | ABC Holdings - Probrands"))
					.contains("Anchor: Probrands")
					.contains("Supplier: ABC Holdings")
					.contains("Supplier Facility: Not set up yet");
		}

		@Test
		void aSupplierAlreadySetUpIsToldItCanSubmitNow() {

			notifier.supplierLinked(entry, anchor, supplier, true);

			var body = ArgumentCaptor.forClass(String.class);
			verify(notificationService, times(2)).sendEmail(any(String[].class), anyString(), body.capture(), eq(true));
			assertThat(body.getAllValues().get(0)).contains("They can now submit invoices against Probrands")
					.doesNotContain("Once the bank has set up");
			assertThat(body.getAllValues().get(1)).contains("You can now submit invoices against Probrands");
		}

		@Test
		void unlinkingSaysInFlightInvoicesCarryOn() {

			notifier.supplierUnlinked(anchor, supplier);

			var subject = ArgumentCaptor.forClass(String.class);
			var body = ArgumentCaptor.forClass(String.class);
			verify(notificationService, times(2)).sendEmail(any(String[].class), subject.capture(), body.capture(), eq(true));
			assertThat(subject.getAllValues()).containsExactly(
					"Supplier Removed From Your Approved List | ABC Holdings", "Removed as a Supplier of Probrands");
			assertThat(body.getAllValues()).allSatisfy(text ->
					assertThat(text).contains("Invoices already submitted continue"));
			bankEmailBody("Supplier Unlinked From Anchor | ABC Holdings - Probrands");
		}

		@Test
		void companyNamesAreEscapedInTheBody() {

			var hostile = participant("supplier-1", "A&B <b>Ltd</b>");

			notifier.supplierUnlinked(anchor, hostile);

			var body = ArgumentCaptor.forClass(String.class);
			verify(notificationService, times(2)).sendEmail(any(String[].class), anyString(), body.capture(), eq(true));
			assertThat(body.getAllValues()).allSatisfy(text ->
					assertThat(text).contains("A&amp;B &lt;b&gt;Ltd&lt;/b&gt;").doesNotContain("<b>Ltd"));
		}
	}
}
