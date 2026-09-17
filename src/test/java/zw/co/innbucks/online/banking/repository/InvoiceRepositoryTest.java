package zw.co.innbucks.online.banking.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.domain.enums.InvoiceStatus;
import zw.co.innbucks.online.banking.domain.model.Invoice;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Contract of the one back-office list/export query.
 * <p>
 * ⚠ SCOPE, so nobody trusts this further than it goes: these run on H2, which happily evaluates an
 * untyped null bind. PostgreSQL does not — it needs every nullable parameter to say what type it is,
 * and the CASTs in {@code searchBackOffice} are what tell it. Deleting those CASTs keeps this class
 * green and 500s the real screen. What this class DOES protect: the HQL still parses (a bad cast
 * target stops the application booting, not just this query), and the null-tolerant filter contract
 * — every filter optional, composing in any combination — which is what makes the exported CSV
 * provably the same result set the screen is showing.
 */
@DataJpaTest
@ActiveProfiles("test")
class InvoiceRepositoryTest {

	private static final LocalDateTime LONG_AGO = LocalDateTime.of(2000, 1, 1, 0, 0);
	private static final LocalDateTime TOMORROW = LocalDateTime.now().plusDays(1);

	@Autowired
	private TestEntityManager entityManager;
	@Autowired
	private InvoiceRepository invoiceRepository;

	private Invoice persistInvoice(String invoiceNumber, String supplierName, String debtorName,
			String reference, InvoiceStatus status) {

		var invoice = Invoice.builder()
				.clientId("client-1")
				.invoiceNumber(invoiceNumber)
				.amount(BigDecimal.valueOf(999))
				.currency(Currency.USD)
				.issueDate(LocalDate.now())
				.dueDate(LocalDate.now().plusDays(30))
				.settlementAccount("010060083500001")
				.supplierName(supplierName)
				.debtorParticipantId("debtor-1")
				.debtorName(debtorName)
				.reference(reference)
				.status(status)
				.build();
		return entityManager.persistFlushFind(invoice);
	}

	@Test
	void searchBackOfficeReturnsEverythingWhenNoFilterIsGiven() {

		persistInvoice("INV-001", "ABC Holdings", "Probrands", "IBZ001", InvoiceStatus.ERROR);
		persistInvoice("INV-002", "Delta Supplies", "Probrands", "IBZ002", InvoiceStatus.DISBURSED);

		// The default state of the screen: no tab, no search term, no date window. Every parameter
		// null — the shape that has to work before any filtered one matters.
		var results = invoiceRepository.searchBackOffice(null, null, null, null, PageRequest.of(0, 10));

		assertThat(results.getTotalElements()).isEqualTo(2);
	}

	@Test
	void searchBackOfficeFiltersByStatus() {

		persistInvoice("INV-001", "ABC Holdings", "Probrands", "IBZ001", InvoiceStatus.ERROR);
		persistInvoice("INV-002", "Delta Supplies", "Probrands", "IBZ002", InvoiceStatus.DISBURSED);

		var results = invoiceRepository.searchBackOffice(InvoiceStatus.ERROR, null, null, null,
				PageRequest.of(0, 10));

		assertThat(results.getContent()).extracting(Invoice::getInvoiceNumber).containsExactly("INV-001");
	}

	@Test
	void searchBackOfficeMatchesEverySearchableFieldCaseInsensitively() {

		persistInvoice("INV-001", "ABC Holdings", "Probrands", "IBZ001", InvoiceStatus.ERROR);
		persistInvoice("INV-002", "Delta Supplies", "Innscor", "IBZ002", InvoiceStatus.DISBURSED);

		var page = PageRequest.of(0, 10);

		assertThat(invoiceRepository.searchBackOffice(null, "inv-001", null, null, page).getContent())
				.extracting(Invoice::getInvoiceNumber).containsExactly("INV-001");
		assertThat(invoiceRepository.searchBackOffice(null, "abc", null, null, page).getContent())
				.extracting(Invoice::getInvoiceNumber).containsExactly("INV-001");
		assertThat(invoiceRepository.searchBackOffice(null, "innscor", null, null, page).getContent())
				.extracting(Invoice::getInvoiceNumber).containsExactly("INV-002");
		assertThat(invoiceRepository.searchBackOffice(null, "ibz002", null, null, page).getContent())
				.extracting(Invoice::getInvoiceNumber).containsExactly("INV-002");
	}

	@Test
	void searchBackOfficeAppliesTheDateWindow() {

		persistInvoice("INV-001", "ABC Holdings", "Probrands", "IBZ001", InvoiceStatus.ERROR);

		var page = PageRequest.of(0, 10);

		// Inside the window, then a window that starts after it was created.
		assertThat(invoiceRepository.searchBackOffice(null, null, LONG_AGO, TOMORROW, page).getTotalElements())
				.isEqualTo(1);
		assertThat(invoiceRepository.searchBackOffice(null, null, TOMORROW, null, page).getTotalElements())
				.isZero();
		// Upper bound only, and lower bound only — each half of the window works on its own.
		assertThat(invoiceRepository.searchBackOffice(null, null, null, TOMORROW, page).getTotalElements())
				.isEqualTo(1);
		assertThat(invoiceRepository.searchBackOffice(null, null, LONG_AGO, null, page).getTotalElements())
				.isEqualTo(1);
	}

	@Test
	void searchBackOfficeCombinesStatusSearchAndDateWindow() {

		persistInvoice("INV-001", "ABC Holdings", "Probrands", "IBZ001", InvoiceStatus.ERROR);
		persistInvoice("INV-002", "ABC Holdings", "Probrands", "IBZ002", InvoiceStatus.DISBURSED);

		var results = invoiceRepository.searchBackOffice(InvoiceStatus.ERROR, "abc", LONG_AGO, TOMORROW,
				PageRequest.of(0, 10));

		assertThat(results.getContent()).extracting(Invoice::getInvoiceNumber).containsExactly("INV-001");
	}

	/**
	 * The DEBTOR's reads: scoped by debtorParticipantId exactly as the supplier's are by clientId, so the
	 * anchor's confirmation pages can never be pointed at another debtor's invoice by id.
	 */
	@Test
	void debtorReadsAreScopedToTheDebtor() {

		var mine = persistInvoice("INV-001", "ABC Holdings", "Probrands", "IBZ001", InvoiceStatus.PENDING_DEBTOR_APPROVAL);
		persistInvoice("INV-002", "Glowify", "Probrands", "IBZ002", InvoiceStatus.APPROVED);

		assertThat(invoiceRepository.findFirstByIdAndDebtorParticipantId(mine.getId(), "debtor-1")).isPresent();
		assertThat(invoiceRepository.findFirstByIdAndDebtorParticipantId(mine.getId(), "debtor-2")).isEmpty();

		assertThat(invoiceRepository.findAllByDebtorParticipantId("debtor-1", PageRequest.of(0, 10)).getTotalElements())
				.isEqualTo(2);
		assertThat(invoiceRepository.findAllByDebtorParticipantId("debtor-2", PageRequest.of(0, 10)).getTotalElements())
				.isZero();
		// the debtor searches by the SUPPLIER's name (the supplier searches by the debtor's)
		assertThat(invoiceRepository.searchByDebtorParticipantId("debtor-1", "glow", PageRequest.of(0, 10)).getContent())
				.extracting(Invoice::getInvoiceNumber).containsExactly("INV-002");
		assertThat(invoiceRepository.countByDebtorParticipantIdAndStatus("debtor-1", InvoiceStatus.PENDING_DEBTOR_APPROVAL))
				.isEqualTo(1);
	}

	/**
	 * Neither the anchor nor the bank sees an invoice before the supplier's own approval chain has
	 * finished: INITIATED / PARTIALLY_APPROVED rows are invisible to both lists and to the anchor's
	 * read by id, and a cancellation from before the debtor leg opened stays invisible while one from
	 * after it (supplierApprovedAt stamped) shows. The one JPQL fragment serves every one of these.
	 */
	@Test
	void anchorAndBankSeeOnlyWhatHasLeftTheSupplier() {

		var withSupplier = persistInvoice("INV-001", "ABC Holdings", "Probrands", "IBZ001", InvoiceStatus.INITIATED);
		persistInvoice("INV-002", "ABC Holdings", "Probrands", "IBZ002", InvoiceStatus.PARTIALLY_APPROVED);
		var withAnchor = persistInvoice("INV-003", "ABC Holdings", "Probrands", "IBZ003", InvoiceStatus.PENDING_DEBTOR_APPROVAL);
		persistInvoice("INV-004", "ABC Holdings", "Probrands", "IBZ004", InvoiceStatus.CANCELLED);
		var cancelledLater = persistInvoice("INV-005", "ABC Holdings", "Probrands", "IBZ005", InvoiceStatus.CANCELLED);
		cancelledLater.setSupplierApprovedAt(java.time.LocalDateTime.now());
		invoiceRepository.save(cancelledLater);
		var legacyDisbursed = persistInvoice("INV-006", "ABC Holdings", "Probrands", "IBZ006", InvoiceStatus.DISBURSED);

		var anchorSees = invoiceRepository.findAllByDebtorParticipantId("debtor-1", PageRequest.of(0, 10)).getContent();
		assertThat(anchorSees).extracting(Invoice::getInvoiceNumber)
				.containsExactlyInAnyOrder("INV-003", "INV-005", "INV-006");
		assertThat(invoiceRepository.findVisibleByIdAndDebtorParticipantId(withSupplier.getId(), "debtor-1")).isEmpty();
		assertThat(invoiceRepository.findVisibleByIdAndDebtorParticipantId(withAnchor.getId(), "debtor-1")).isPresent();

		var bankSees = invoiceRepository.searchBackOffice(null, null, null, null, PageRequest.of(0, 10)).getContent();
		assertThat(bankSees).extracting(Invoice::getInvoiceNumber)
				.containsExactlyInAnyOrder("INV-003", "INV-005", "INV-006");
		assertThat(legacyDisbursed.getSupplierApprovedAt()).as("legacy rows carry no marker yet are visible").isNull();
	}
}
