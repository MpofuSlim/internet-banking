package zw.co.innbucks.online.banking.domain.mapper;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import zw.co.innbucks.online.banking.domain.enums.DisbursementStage;
import zw.co.innbucks.online.banking.domain.enums.InvoiceDecisionParty;
import zw.co.innbucks.online.banking.domain.model.Invoice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MapStruct maps by name and drops what it cannot match SILENTLY — a renamed or removed DTO field
 * takes its value off every back-office screen with a green build. These assertions exist so the
 * disbursement facts the credit team recovers a failed invoice from cannot vanish in a refactor.
 */
class InvoiceMapperTest {

	private final InvoiceMapper mapper = new InvoiceMapperImpl();

	@Test
	@DisplayName("disbursement diagnostics reach the DTO")
	void mapsDisbursementDiagnostics() {

		var invoice = new Invoice();
		invoice.setDisbursementAttempts(3);
		invoice.setLoanAccount("0000000115");
		invoice.setBankApplicationId("APP-88");
		invoice.setDisbursementStage(DisbursementStage.SANCTIONED);
		invoice.setDisbursementOutcomeUnknown(true);

		var dto = mapper.mapFromDomain(invoice);

		assertEquals(3, dto.getDisbursementAttempts());
		assertEquals("0000000115", dto.getLoanAccount());
		assertEquals("APP-88", dto.getBankApplicationId());
		assertEquals(DisbursementStage.SANCTIONED, dto.getDisbursementStage());
		// the flag the retry endpoint gates the double-pay path on — losing it silently downgrades
		// an outcome-unknown park to an ordinary retryable failure in the UI
		assertTrue(dto.isDisbursementOutcomeUnknown());
	}

	@Test
	@DisplayName("clientDisplayStatus splits ERROR by whether the bank has approved")
	void derivesClientDisplayStatus() {

		// ERROR after bank approval = disbursement recovery — the customer's payout is in flight
		var recovering = new Invoice();
		recovering.setStatus(zw.co.innbucks.online.banking.domain.enums.InvoiceStatus.ERROR);
		recovering.setBoApprovedByName("Denzel Madya");
		assertEquals("PROCESSING_PAYOUT", mapper.mapFromDomain(recovering).getClientDisplayStatus());

		// ERROR with no bank approval = the submission never queued — resubmitting is the fix
		var failedSubmission = new Invoice();
		failedSubmission.setStatus(zw.co.innbucks.online.banking.domain.enums.InvoiceStatus.ERROR);
		assertEquals("SUBMISSION_FAILED", mapper.mapFromDomain(failedSubmission).getClientDisplayStatus());

		// every other status passes through unchanged
		var disbursed = new Invoice();
		disbursed.setStatus(zw.co.innbucks.online.banking.domain.enums.InvoiceStatus.DISBURSED);
		assertEquals("DISBURSED", mapper.mapFromDomain(disbursed).getClientDisplayStatus());
	}

	@Test
	@DisplayName("settlement account is masked on the way out")
	void masksSettlementAccount() {

		var invoice = new Invoice();
		invoice.setSettlementAccount("1234567890");

		var dto = mapper.mapFromDomain(invoice);

		assertNotEquals("1234567890", dto.getSettlementAccount(),
				"unmasked settlement account leaked onto the wire");
		assertTrue(dto.getSettlementAccount().indexOf('*') >= 0);
	}

	/**
	 * The supplier's copy names the debtor COMPANY, never the debtor's staff (user decision 2026-09-22):
	 * the confirmation list collapses to the company, the debtor's decider (PREPENDED, so first) becomes
	 * the company, and anything already on the list stays as it was.
	 */
	@Test
	@DisplayName("supplier copy substitutes the debtor company for its staff")
	void supplierCopyNamesTheDebtorCompanyOnly() {

		var invoice = new Invoice();
		invoice.setDebtorName("Probrands");
		invoice.setDebtorConfirmedBy(new java.util.ArrayList<>(java.util.List.of("Peter Johns", "Jane Doe")));
		invoice.setRejectedBy(new java.util.ArrayList<>(java.util.List.of("Peter Johns", "Munya Brown")));
		invoice.setRejectedByParty(InvoiceDecisionParty.DEBTOR);

		var dto = mapper.mapForSupplier(invoice);

		assertEquals(java.util.List.of("Probrands"), dto.getDebtorConfirmedBy());
		assertEquals(java.util.List.of("Probrands", "Munya Brown"), dto.getRejectedBy());
		assertEquals(InvoiceDecisionParty.DEBTOR, dto.getRejectedByParty());
		// the other copies are untouched
		assertEquals(java.util.List.of("Peter Johns", "Jane Doe"), mapper.mapFromDomain(invoice).getDebtorConfirmedBy());
	}

	/** The supplier's OWN approvers refusing is the supplier's business — their names stay. */
	@Test
	@DisplayName("supplier copy keeps its own approvers' refusal as recorded")
	void supplierCopyKeepsASupplierRefusalNamed() {

		var invoice = new Invoice();
		invoice.setDebtorName("Probrands");
		invoice.setRejectedBy(new java.util.ArrayList<>(java.util.List.of("Munya Brown")));
		invoice.setRejectedByParty(InvoiceDecisionParty.SUPPLIER);

		assertEquals(java.util.List.of("Munya Brown"), mapper.mapForSupplier(invoice).getRejectedBy());
	}

	@Test
	@DisplayName("supplier copy leaves empty decision lists alone")
	void supplierCopyLeavesEmptyListsAlone() {

		var invoice = new Invoice();
		invoice.setDebtorName("Probrands");

		var dto = mapper.mapForSupplier(invoice);

		assertTrue(dto.getDebtorConfirmedBy().isEmpty());
		assertTrue(dto.getRejectedBy().isEmpty());
	}

	/** The debtor's copy withholds the supplier's bank figures as well as its pricing. */
	@Test
	@DisplayName("debtor copy withholds what the bank paid the supplier")
	void debtorCopyWithholdsTheBankFigures() {

		var invoice = new Invoice();
		invoice.setBankApprovedLimit(new java.math.BigDecimal("2000.00"));
		invoice.setBankChargeAmount(new java.math.BigDecimal("89.40"));
		invoice.setBankNetDisbursementAmount(new java.math.BigDecimal("1910.60"));
		invoice.setDisbursedAmount(new java.math.BigDecimal("1910.60"));
		invoice.setDisbursementReference("1626856:1541806");

		var dto = mapper.mapForDebtor(invoice);

		assertTrue(dto.getBankApprovedLimit() == null && dto.getBankChargeAmount() == null
				&& dto.getBankNetDisbursementAmount() == null && dto.getDisbursedAmount() == null
				&& dto.getDisbursementReference() == null, "bank figures leaked to the debtor");
	}

	/** resolveBankNet: the bank's own net wins; else limit − charge; else nothing (never the balance). */
	@Test
	@DisplayName("resolveBankNet prefers the bank's net, derives from limit − charge, else null")
	void resolveBankNetBranches() {

		var invoice = new Invoice();
		invoice.setBankAvailableBalance(java.math.BigDecimal.ZERO);
		assertEquals(null, invoice.resolveBankNet(), "no figures → no net, never the balance");

		invoice.setBankApprovedLimit(new java.math.BigDecimal("2000.00"));
		assertEquals(null, invoice.resolveBankNet(), "limit without a charge is not a net");

		invoice.setBankChargeAmount(new java.math.BigDecimal("89.40"));
		assertEquals(0, new java.math.BigDecimal("1910.60").compareTo(invoice.resolveBankNet()));

		invoice.setBankNetDisbursementAmount(new java.math.BigDecimal("1910.55"));
		assertEquals(0, new java.math.BigDecimal("1910.55").compareTo(invoice.resolveBankNet()),
				"the bank's own figure wins over the derivation");
	}
}
