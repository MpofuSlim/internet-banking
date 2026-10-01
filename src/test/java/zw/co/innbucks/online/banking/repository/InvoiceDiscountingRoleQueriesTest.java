package zw.co.innbucks.online.banking.repository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.model.InvoiceDiscountingFacility;
import zw.co.innbucks.online.banking.domain.model.Participant;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Who counts as a supplier or a debtor is decided by the participant's facility row, which lives in
 * its own table. These reads feed the debtor picker, the anchor list and the back-office
 * supplier/debtor lists: a wrong one hides a configured client, or lists one whose facility was
 * removed.
 */
@DataJpaTest
@ActiveProfiles("test")
class InvoiceDiscountingRoleQueriesTest {

	@Autowired private TestEntityManager entityManager;
	@Autowired private ParticipantRepository participantRepository;
	@Autowired private InvoiceDiscountingFacilityRepository facilityRepository;

	private Participant supplier;
	private Participant debtor;
	private Participant both;

	@BeforeEach
	void setUp() {

		supplier = corporate("Supplier Ltd", true, false, null);
		debtor = corporate("Anchor Ltd", false, true, null);
		both = corporate("Both Ltd", true, true, null);
		// a removed facility is a soft delete — the client stops counting the moment it goes
		corporate("Removed Ltd", true, true, LocalDateTime.now());
		// never configured: no facility row at all
		corporate("Plain Ltd", null, null, null);
		entityManager.clear();
	}

	private Participant corporate(String name, Boolean supplierEnabled, Boolean debtorEnabled, LocalDateTime removed) {

		var participant = entityManager.persistAndFlush(Participant.builder()
				.name(name).email(name.toLowerCase().replace(' ', '.') + "@example.com")
				.participantType(ParticipantType.CORPORATE).active(true).build());
		if (supplierEnabled != null) {
			var facility = InvoiceDiscountingFacility.builder()
					.participantId(participant.getId())
					.supplierEnabled(supplierEnabled)
					.debtorEnabled(debtorEnabled)
					.build();
			facility.setDeleted(removed);
			entityManager.persistAndFlush(facility);
		}
		return participant;
	}

	@Test
	void suppliersAndDebtorsAreReadFromLiveFacilities() {

		assertThat(participantRepository.findEnabledSuppliers()).extracting(Participant::getName)
				.containsExactly("Both Ltd", "Supplier Ltd");
		assertThat(participantRepository.findEnabledDebtors()).extracting(Participant::getName)
				.containsExactly("Anchor Ltd", "Both Ltd");
		assertThat(participantRepository.findEnabledDebtorsExcluding(both.getId())).extracting(Participant::getName)
				.containsExactly("Anchor Ltd");
	}

	@Test
	void pagedAndSearchedListsApplyTheSameRule() {

		var page = PageRequest.of(0, 10);
		assertThat(participantRepository.findEnabledSuppliers(page).getTotalElements()).isEqualTo(2);
		assertThat(participantRepository.findEnabledDebtors(page).getTotalElements()).isEqualTo(2);
		assertThat(participantRepository.searchSuppliers("supplier", page).getContent())
				.extracting(Participant::getName).containsExactly("Supplier Ltd");
		assertThat(participantRepository.searchDebtors("removed", page).getContent()).isEmpty();
	}

	@Test
	void enablementChecksIgnoreRemovedAndMissingFacilities() {

		assertThat(facilityRepository.existsByParticipantIdAndSupplierEnabledTrue(supplier.getId())).isTrue();
		assertThat(facilityRepository.existsByParticipantIdAndSupplierEnabledTrue(debtor.getId())).isFalse();
		assertThat(facilityRepository.existsByParticipantIdAndDebtorEnabledTrue(debtor.getId())).isTrue();
		assertThat(facilityRepository.findFirstByParticipantId("no-such-participant")).isEmpty();
	}
}
