package zw.co.innbucks.online.banking.domain.mapper;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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
		invoice.setExternalReference("APP-88");
		invoice.setDisbursementOutcomeUnknown(true);

		var dto = mapper.mapFromDomain(invoice);

		assertEquals(3, dto.getDisbursementAttempts());
		assertEquals("0000000115", dto.getLoanAccount());
		assertEquals("APP-88", dto.getExternalReference());
		// the flag the retry endpoint gates the double-pay path on — losing it silently downgrades
		// an outcome-unknown park to an ordinary retryable failure in the UI
		assertTrue(dto.isDisbursementOutcomeUnknown());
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
}
