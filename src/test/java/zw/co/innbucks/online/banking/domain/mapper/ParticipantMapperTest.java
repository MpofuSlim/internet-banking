package zw.co.innbucks.online.banking.domain.mapper;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.support.InMemoryFacilityService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static zw.co.innbucks.online.banking.support.TestFixtures.PARTICIPANT_ID;

/**
 * The corporate invoice-discounting screen renders ParticipantDto, but the fields it edits live on the
 * participant's InvoiceDiscountingFacility. If a DTO reached the page without them the page would load
 * blank — and saving it would switch the supplier OFF and clear its rates. Nothing else renders the
 * template in the suite, so these assertions are what fail the build instead of the page.
 */
class ParticipantMapperTest {

	private final ParticipantMapper mapper = new ParticipantMapperImpl();
	private final InMemoryFacilityService facilities = spy(new InMemoryFacilityService());

	ParticipantMapperTest() {
		mapper.userService = mock(zw.co.innbucks.online.banking.service.impl.UserService.class);
		mapper.accountService = mock(zw.co.innbucks.online.banking.service.ClientAccountService.class);
		mapper.facilityService = facilities;
	}

	private void configureFacility(String participantId) {
		var facility = facilities.of(participantId);
		facility.setSupplierEnabled(true);
		facility.setSupplierLimit(new BigDecimal("100000.00"));
		facility.setSupplierLimitExpiry(LocalDate.of(2027, 12, 31));
		facility.setDebtorLimit(new BigDecimal("50000.00"));
		facility.setDiscountRate(new BigDecimal("12.00"));
		facility.setFeeRate(new BigDecimal("2.50"));
		facility.setBankClientId("012216");
		facility.setBankFacilityAccount("010060137450001");
	}

	private static Participant participant(String id) {
		var participant = new Participant();
		participant.setId(id);
		return participant;
	}

	@Test
	@DisplayName("invoice discounting facility config reaches the DTO")
	void mapsInvoiceDiscountingConfig() {

		configureFacility(PARTICIPANT_ID);

		var dto = mapper.mapFromDomain(participant(PARTICIPANT_ID));

		assertTrue(dto.isInvoiceDiscountingSupplierEnabled());
		assertEquals(new BigDecimal("100000.00"), dto.getDiscountingSupplierLimit());
		assertEquals(LocalDate.of(2027, 12, 31), dto.getDiscountingSupplierLimitExpiry());
		assertEquals(new BigDecimal("50000.00"), dto.getDiscountingDebtorLimit());
		assertEquals(new BigDecimal("12.00"), dto.getDiscountingDiscountRate());
		assertEquals(new BigDecimal("2.50"), dto.getDiscountingFeeRate());
		assertEquals("012216", dto.getBankClientId());
		assertEquals("010060137450001", dto.getBankFacilityAccount());
	}

	@Test
	@DisplayName("a list fills every row from ONE facility read")
	void listFillsEveryRowWithOneRead() {

		configureFacility("configured");

		var dtos = mapper.mapFromDomainList(List.of(participant("configured"), participant("never-configured")));

		assertTrue(dtos.get(0).isInvoiceDiscountingSupplierEnabled());
		assertEquals("012216", dtos.get(0).getBankClientId());
		assertFalse(dtos.get(1).isInvoiceDiscountingSupplierEnabled());
		verify(facilities, times(1)).findAllByParticipantIdIn(anyCollection());
	}

	@Test
	@DisplayName("a participant with no facility maps to all-off, not an error")
	void noFacilityMapsToAllOff() {

		var dto = mapper.mapFromDomain(participant(PARTICIPANT_ID));

		assertFalse(dto.isInvoiceDiscountingSupplierEnabled());
		assertFalse(dto.isInvoiceDiscountingDebtorEnabled());
		assertNull(dto.getDiscountingSupplierLimit());
		assertNull(dto.getBankClientId());
	}
}
