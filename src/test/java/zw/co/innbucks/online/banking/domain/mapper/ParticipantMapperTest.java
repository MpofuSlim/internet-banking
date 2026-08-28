package zw.co.innbucks.online.banking.domain.mapper;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import zw.co.innbucks.online.banking.domain.model.Participant;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static zw.co.innbucks.online.banking.support.TestFixtures.PARTICIPANT_ID;

/**
 * MapStruct maps by name and drops what it cannot match SILENTLY — the corporate
 * invoice-discounting screen 500'd in QA because the per-supplier rates existed on the entity but
 * not on ParticipantDto, and 1600+ green tests never noticed (nothing renders the template). These
 * assertions pin the facility-config fields the back-office screen renders, so removing one from
 * the DTO fails the build instead of the page.
 */
class ParticipantMapperTest {

	private final ParticipantMapper mapper = new ParticipantMapperImpl();

	ParticipantMapperTest() {
		mapper.userService = mock(zw.co.innbucks.online.banking.service.impl.UserService.class);
		mapper.accountService = mock(zw.co.innbucks.online.banking.service.ClientAccountService.class);
	}

	@Test
	@DisplayName("invoice discounting facility config reaches the DTO")
	void mapsInvoiceDiscountingConfig() {

		var participant = new Participant();
		participant.setId(PARTICIPANT_ID);
		participant.setInvoiceDiscountingSupplierEnabled(true);
		participant.setDiscountingSupplierLimit(new BigDecimal("100000.00"));
		participant.setDiscountingSupplierLimitExpiry(LocalDate.of(2027, 12, 31));
		participant.setDiscountingDebtorLimit(new BigDecimal("50000.00"));
		participant.setDiscountingDiscountRate(new BigDecimal("12.00"));
		participant.setDiscountingFeeRate(new BigDecimal("2.50"));
		participant.setBankClientId("012216");

		var dto = mapper.mapFromDomain(participant);

		assertTrue(dto.isInvoiceDiscountingSupplierEnabled());
		assertEquals(new BigDecimal("100000.00"), dto.getDiscountingSupplierLimit());
		assertEquals(LocalDate.of(2027, 12, 31), dto.getDiscountingSupplierLimitExpiry());
		assertEquals(new BigDecimal("50000.00"), dto.getDiscountingDebtorLimit());
		// the per-supplier rates the config screen edits — absent from the DTO, the whole
		// screen 500s on render (EL1008E), which no service-level test can see
		assertEquals(new BigDecimal("12.00"), dto.getDiscountingDiscountRate());
		assertEquals(new BigDecimal("2.50"), dto.getDiscountingFeeRate());
		assertEquals("012216", dto.getBankClientId());
	}
}
