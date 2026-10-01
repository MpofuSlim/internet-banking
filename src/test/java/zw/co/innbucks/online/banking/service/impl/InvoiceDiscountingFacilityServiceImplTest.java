package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.online.banking.domain.model.InvoiceDiscountingFacility;
import zw.co.innbucks.online.banking.repository.InvoiceDiscountingFacilityRepository;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InvoiceDiscountingFacilityServiceImplTest {

	@Mock private InvoiceDiscountingFacilityRepository repository;

	@InjectMocks
	private InvoiceDiscountingFacilityServiceImpl service;

	/** No row ≡ everything off — and a READ must never create one. */
	@Test
	void noRowMeansAllOffAndNothingIsPersisted() {

		when(repository.findFirstByParticipantId("client-1")).thenReturn(Optional.empty());

		var facility = service.getOrNew("client-1");

		assertThat(facility.getId()).isNull();
		assertThat(facility.getParticipantId()).isEqualTo("client-1");
		assertThat(facility.isSupplierEnabled()).isFalse();
		assertThat(facility.isDebtorEnabled()).isFalse();
		verify(repository, never()).saveAndFlush(any());
	}

	/** getOrNew hands back the EXISTING row, so a config save updates it rather than adding a second. */
	@Test
	void existingRowIsReturnedNotDuplicated() {

		var existing = InvoiceDiscountingFacility.builder().participantId("client-1").supplierEnabled(true).build();
		existing.setId("facility-1");
		when(repository.findFirstByParticipantId("client-1")).thenReturn(Optional.of(existing));

		assertThat(service.getOrNew("client-1")).isSameAs(existing);
	}

	@Test
	void enablementChecksNeverQueryForANullParticipant() {

		assertThat(service.isSupplierEnabled(null)).isFalse();
		assertThat(service.isDebtorEnabled(null)).isFalse();
		verify(repository, never()).existsByParticipantIdAndSupplierEnabledTrue(any());
		verify(repository, never()).existsByParticipantIdAndDebtorEnabledTrue(any());
	}

	@Test
	void bulkLookupIsKeyedByParticipantAndSkipsTheEmptyCase() {

		var a = InvoiceDiscountingFacility.builder().participantId("a").build();
		when(repository.findAllByParticipantIdIn(List.of("a", "b"))).thenReturn(List.of(a));

		assertThat(service.findAllByParticipantIdIn(List.of("a", "b"))).containsOnlyKeys("a");
		assertThat(service.findAllByParticipantIdIn(List.of())).isEmpty();
		verify(repository, org.mockito.Mockito.times(1)).findAllByParticipantIdIn(anyCollection());
	}
}
