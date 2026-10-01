package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.dto.AddDebtorSupplierDto;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.model.DebtorSupplier;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.repository.DebtorSupplierRepository;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.support.InMemoryFacilityService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DebtorSupplierServiceImplTest {

	private static final String DEBTOR_ID   = "debtor-1";
	private static final String SUPPLIER_ID = "supplier-1";

	@Mock private DebtorSupplierRepository repository;
	@Mock private ParticipantService       participantService;
	@Mock private AuditEventPublisher      auditEventPublisher;
	@Mock private InvoiceFacilityNotifier  facilityNotifier;

	private final InMemoryFacilityService facilities = new InMemoryFacilityService();

	private DebtorSupplierServiceImpl service;

	@BeforeEach
	void setUp() {
		service = new DebtorSupplierServiceImpl(repository, participantService, facilities, auditEventPublisher,
				facilityNotifier);
		MockSecurityContext.setDefaultUser();
		lenient().when(repository.saveAndFlush(any(DebtorSupplier.class))).thenAnswer(i -> {
			DebtorSupplier saved = i.getArgument(0);
			if (saved.getId() == null) {
				saved.setId("entry-1");
			}
			return saved;
		});
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	private static Participant corporate(String id, String name) {
		var participant = new Participant();
		participant.setId(id);
		participant.setName(name);
		participant.setParticipantType(ParticipantType.CORPORATE);
		participant.setActive(true);
		return participant;
	}

	private static AddDebtorSupplierDto request(String supplierId, String discountRate, String feeRate) {
		var request = new AddDebtorSupplierDto();
		request.setSupplierParticipantId(supplierId);
		request.setSuggestedDiscountRate(discountRate == null ? null : new BigDecimal(discountRate));
		request.setSuggestedFeeRate(feeRate == null ? null : new BigDecimal(feeRate));
		return request;
	}

	private static DebtorSupplier entry(String id, String debtorId, String supplierId, String discountRate) {
		var entry = DebtorSupplier.builder()
				.debtorParticipantId(debtorId)
				.supplierParticipantId(supplierId)
				.suggestedDiscountRate(discountRate == null ? null : new BigDecimal(discountRate))
				.capturedByName("Credit Officer")
				.build();
		entry.setId(id);
		entry.setCreated(LocalDateTime.now());
		return entry;
	}

	@Nested
	class Add {

		@Test
		void listsTheSupplierWithTheSuggestedRatesAndAuditsIt() {

			when(participantService.get(DEBTOR_ID)).thenReturn(Optional.of(corporate(DEBTOR_ID, "Anchor Ltd")));
			when(participantService.get(SUPPLIER_ID)).thenReturn(Optional.of(corporate(SUPPLIER_ID, "Supplier Ltd")));
			when(repository.existsByDebtorParticipantIdAndSupplierParticipantId(DEBTOR_ID, SUPPLIER_ID))
					.thenReturn(false);

			var dto = service.add(DEBTOR_ID, request(SUPPLIER_ID, "12.00", "2.50"));

			var saved = ArgumentCaptor.forClass(DebtorSupplier.class);
			verify(repository).saveAndFlush(saved.capture());
			assertThat(saved.getValue().getDebtorParticipantId()).isEqualTo(DEBTOR_ID);
			assertThat(saved.getValue().getSupplierParticipantId()).isEqualTo(SUPPLIER_ID);
			assertThat(saved.getValue().getSuggestedDiscountRate()).isEqualByComparingTo("12.00");
			assertThat(saved.getValue().getSuggestedFeeRate()).isEqualByComparingTo("2.50");
			assertThat(saved.getValue().getCapturedBy()).isNotBlank();

			assertThat(dto.getSupplierName()).isEqualTo("Supplier Ltd");
			assertThat(dto.isSupplierEnabled()).isFalse();   // listed before setup — the normal case

			@SuppressWarnings("unchecked")
			var details = (ArgumentCaptor<Map<String, Object>>) (ArgumentCaptor<?>) ArgumentCaptor.forClass(Map.class);
			verify(auditEventPublisher).publishSuccess(eq(AuditAction.INVOICE_DISCOUNTING_ANCHOR_SUPPLIER_ADDED),
					eq("DebtorSupplier"), eq("entry-1"), details.capture());
			assertThat(details.getValue())
					.containsEntry("debtorName", "Anchor Ltd")
					.containsEntry("supplierName", "Supplier Ltd");

			// anchor, supplier and bank are told — with whether the supplier can submit yet
			verify(facilityNotifier).supplierLinked(eq(saved.getValue()),
					argThat(p -> DEBTOR_ID.equals(p.getId())), argThat(p -> SUPPLIER_ID.equals(p.getId())), eq(false));
		}

		@Test
		void refusesASupplierAlreadyOnTheList() {

			when(participantService.get(DEBTOR_ID)).thenReturn(Optional.of(corporate(DEBTOR_ID, "Anchor Ltd")));
			when(participantService.get(SUPPLIER_ID)).thenReturn(Optional.of(corporate(SUPPLIER_ID, "Supplier Ltd")));
			when(repository.existsByDebtorParticipantIdAndSupplierParticipantId(DEBTOR_ID, SUPPLIER_ID))
					.thenReturn(true);

			assertThatThrownBy(() -> service.add(DEBTOR_ID, request(SUPPLIER_ID, null, null)))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("already on the debtor's approved list");

			verify(repository, never()).saveAndFlush(any(DebtorSupplier.class));
			verify(auditEventPublisher).publishDenied(
					eq(AuditAction.INVOICE_DISCOUNTING_ANCHOR_SUPPLIER_ADDED), anyString(), anyMap());
		}

		/**
		 * The exists-check is check-then-insert; the partial unique index is what actually stops two
		 * officers listing the same supplier at once. The loser must see the SAME refusal as the officer
		 * who simply arrived second — not a 500 carrying a constraint name.
		 */
		@Test
		void concurrentDuplicateGetsTheSameRefusalAsThePreCheck() {

			when(participantService.get(DEBTOR_ID)).thenReturn(Optional.of(corporate(DEBTOR_ID, "Anchor Ltd")));
			when(participantService.get(SUPPLIER_ID)).thenReturn(Optional.of(corporate(SUPPLIER_ID, "Supplier Ltd")));
			when(repository.existsByDebtorParticipantIdAndSupplierParticipantId(DEBTOR_ID, SUPPLIER_ID))
					.thenReturn(false);
			when(repository.saveAndFlush(any(DebtorSupplier.class)))
					.thenThrow(new DataIntegrityViolationException("idc_debtor_suppliers_live_pair_unique"));

			assertThatThrownBy(() -> service.add(DEBTOR_ID, request(SUPPLIER_ID, null, null)))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("already on the debtor's approved list");
		}

		@Test
		void refusesACorporateAsItsOwnSupplier() {

			when(participantService.get(DEBTOR_ID)).thenReturn(Optional.of(corporate(DEBTOR_ID, "Anchor Ltd")));

			assertThatThrownBy(() -> service.add(DEBTOR_ID, request(DEBTOR_ID, null, null)))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("its own supplier");

			verify(repository, never()).saveAndFlush(any(DebtorSupplier.class));
		}

		/**
		 * Invoice discounting is corporate-only on both sides. A back-office participant on a lending
		 * list would be the bank's own staff profile; an individual cannot be an anchor or a supplier.
		 */
		@Test
		void refusesANonCorporateSupplier() {

			var individual = corporate(SUPPLIER_ID, "A Person");
			individual.setParticipantType(ParticipantType.INDIVIDUAL);
			when(participantService.get(DEBTOR_ID)).thenReturn(Optional.of(corporate(DEBTOR_ID, "Anchor Ltd")));
			when(participantService.get(SUPPLIER_ID)).thenReturn(Optional.of(individual));

			assertThatThrownBy(() -> service.add(DEBTOR_ID, request(SUPPLIER_ID, null, null)))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Supplier must be a corporate client");
		}

		@Test
		void refusesAnInactiveSupplier() {

			var dormant = corporate(SUPPLIER_ID, "Dormant Ltd");
			dormant.setActive(false);
			when(participantService.get(DEBTOR_ID)).thenReturn(Optional.of(corporate(DEBTOR_ID, "Anchor Ltd")));
			when(participantService.get(SUPPLIER_ID)).thenReturn(Optional.of(dormant));

			assertThatThrownBy(() -> service.add(DEBTOR_ID, request(SUPPLIER_ID, null, null)))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Supplier is not active");
		}

		@Test
		void refusesAnUnknownDebtor() {

			when(participantService.get(DEBTOR_ID)).thenReturn(Optional.empty());

			assertThatThrownBy(() -> service.add(DEBTOR_ID, request(SUPPLIER_ID, null, null)))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Debtor not found");
		}
	}

	@Nested
	class Remove {

		@Test
		void softDeletesTheEntryAndAuditsItBeforeItLeavesTheLiveSet() {

			var entry = entry("entry-1", DEBTOR_ID, SUPPLIER_ID, "12.00");
			when(repository.findFirstByIdAndDebtorParticipantId("entry-1", DEBTOR_ID)).thenReturn(Optional.of(entry));
			when(participantService.get(DEBTOR_ID)).thenReturn(Optional.of(corporate(DEBTOR_ID, "Anchor Ltd")));
			when(participantService.get(SUPPLIER_ID)).thenReturn(Optional.of(corporate(SUPPLIER_ID, "Supplier Ltd")));

			service.remove(DEBTOR_ID, "entry-1");

			// soft delete, never a hard one — the same pair may be listed again later
			assertThat(entry.getDeleted()).isNotNull();
			verify(repository).saveAndFlush(entry);
			verify(repository, never()).delete(any(DebtorSupplier.class));

			verify(auditEventPublisher).publishSuccess(eq(AuditAction.INVOICE_DISCOUNTING_ANCHOR_SUPPLIER_REMOVED),
					eq("DebtorSupplier"), eq("entry-1"), anyMap());
			verify(facilityNotifier).supplierUnlinked(argThat(p -> DEBTOR_ID.equals(p.getId())),
					argThat(p -> SUPPLIER_ID.equals(p.getId())));
		}

		/**
		 * The request path names the debtor whose list is being edited; without scoping, that name is
		 * decoration and a stale or replayed entry id would take a supplier off ANOTHER debtor's list.
		 */
		@Test
		void refusesAnEntryThatBelongsToAnotherDebtor() {

			when(repository.findFirstByIdAndDebtorParticipantId("entry-1", DEBTOR_ID)).thenReturn(Optional.empty());

			assertThatThrownBy(() -> service.remove(DEBTOR_ID, "entry-1"))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("not found");

			verify(repository, never()).saveAndFlush(any(DebtorSupplier.class));
			// recorded against the REMOVE action, not the add one
			verify(auditEventPublisher).publishDenied(
					eq(AuditAction.INVOICE_DISCOUNTING_ANCHOR_SUPPLIER_REMOVED), anyString(), anyMap());
		}
	}

	@Nested
	class Reads {

		@Test
		void gateAnswersFromTheRepository() {

			when(repository.existsByDebtorParticipantIdAndSupplierParticipantId(DEBTOR_ID, SUPPLIER_ID))
					.thenReturn(true);

			assertThat(service.isApprovedSupplier(DEBTOR_ID, SUPPLIER_ID)).isTrue();
			assertThat(service.isApprovedSupplier(DEBTOR_ID, "someone-else")).isFalse();
		}

		@Test
		void candidatesExcludeTheDebtorItselfInactivesAndThoseAlreadyListed() {

			when(repository.findAllByDebtorParticipantIdOrderByCreatedAsc(DEBTOR_ID))
					.thenReturn(List.of(entry("entry-1", DEBTOR_ID, "listed", null)));

			var dormant = corporate("dormant", "Dormant Ltd");
			dormant.setActive(false);
			when(participantService.getParticipantsByType(ParticipantType.CORPORATE)).thenReturn(List.of(
					corporate(DEBTOR_ID, "Anchor Ltd"),
					corporate("listed", "Already Listed Ltd"),
					dormant,
					corporate("zed", "Zed Supplies"),
					corporate("abc", "abc traders")));

			var candidates = service.getCandidates(DEBTOR_ID);

			// sorted case-insensitively by name so the picker reads naturally
			assertThat(candidates).extracting("id").containsExactly("abc", "zed");
		}

		@Test
		void listShowsWhetherEachSupplierIsSetUpYet() {

			when(repository.findAllByDebtorParticipantIdOrderByCreatedAsc(DEBTOR_ID)).thenReturn(List.of(
					entry("entry-1", DEBTOR_ID, "ready", "12.00"),
					entry("entry-2", DEBTOR_ID, "not-yet", null)));
			facilities.of("ready").setSupplierEnabled(true);
			when(participantService.get("ready")).thenReturn(Optional.of(corporate("ready", "Ready Ltd")));
			when(participantService.get("not-yet")).thenReturn(Optional.of(corporate("not-yet", "Not Yet Ltd")));

			var rows = service.getApprovedSuppliers(DEBTOR_ID);

			assertThat(rows).hasSize(2);
			assertThat(rows.get(0).isSupplierEnabled()).isTrue();
			assertThat(rows.get(0).getSuggestedDiscountRate()).isEqualByComparingTo("12.00");
			assertThat(rows.get(1).isSupplierEnabled()).isFalse();
			assertThat(rows.get(1).getSupplierName()).isEqualTo("Not Yet Ltd");
		}

		@Test
		void debtorsListingASupplierFeedThePicker() {

			when(repository.findAllBySupplierParticipantIdOrderByCreatedAsc(SUPPLIER_ID)).thenReturn(List.of(
					entry("entry-1", "debtor-1", SUPPLIER_ID, null),
					entry("entry-2", "debtor-2", SUPPLIER_ID, "10.00")));

			assertThat(service.getDebtorIdsListing(SUPPLIER_ID)).containsExactlyInAnyOrder("debtor-1", "debtor-2");
		}

		/**
		 * An anchor that listed the supplier without pricing them has nothing to suggest — an empty
		 * suggestion on the setup form would read as "zero", which is a real (fee-free) price.
		 */
		@Test
		void rateSuggestionsSkipEntriesWithNoRates() {

			when(repository.findAllBySupplierParticipantIdOrderByCreatedAsc(SUPPLIER_ID)).thenReturn(List.of(
					entry("entry-1", "debtor-1", SUPPLIER_ID, null),
					entry("entry-2", "debtor-2", SUPPLIER_ID, "10.00")));
			when(participantService.get("debtor-2")).thenReturn(Optional.of(corporate("debtor-2", "Pricing Anchor")));

			var suggestions = service.getRateSuggestions(SUPPLIER_ID);

			assertThat(suggestions).hasSize(1);
			assertThat(suggestions.get(0).getDebtorName()).isEqualTo("Pricing Anchor");
			assertThat(suggestions.get(0).getSuggestedDiscountRate()).isEqualByComparingTo("10.00");
			verify(participantService, never()).get("debtor-1");
		}
	}
}
