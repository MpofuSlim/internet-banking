package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.model.NumberSequence;
import zw.co.innbucks.online.banking.repository.NumberSequenceRepository;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReferenceSequenceServiceImplTest {

	@Mock private NumberSequenceRepository repository;
	@Mock private ServiceConfig serviceConfig;

	@InjectMocks private ReferenceSequenceServiceImpl service;

	@Test
	void firstReferenceContinuesFromTheSeedAndIsFormattedForInternationalBanking() {
		when(serviceConfig.getTelegraphicTransferReferenceSeed()).thenReturn(10L);
		when(serviceConfig.getTelegraphicTransferReferencePadWidth()).thenReturn(2);
		// No counter yet — first use seeds it (last-issued = 10), so the first issued number is 11.
		when(repository.findByNameForUpdate(anyString())).thenReturn(Optional.empty());
		when(repository.saveAndFlush(any(NumberSequence.class))).thenAnswer(i -> i.getArgument(0));

		var reference = service.nextTelegraphicTransferReference();

		// YYMMDD (6 digits) + INNTT + the running number (seed + 1)
		assertThat(reference).matches("\\d{6}INNTT11");
	}

	@Test
	void subsequentReferenceIncrementsTheStoredCounter() {
		when(serviceConfig.getTelegraphicTransferReferencePadWidth()).thenReturn(2);
		when(repository.findByNameForUpdate(anyString()))
				.thenReturn(Optional.of(NumberSequence.builder().name("x").currentValue(41).build()));
		when(repository.saveAndFlush(any(NumberSequence.class))).thenAnswer(i -> i.getArgument(0));

		var reference = service.nextTelegraphicTransferReference();

		assertThat(reference).matches("\\d{6}INNTT42");
	}

	@Test
	void padWidthGrowsNaturallyPastItsMinimum() {
		when(serviceConfig.getTelegraphicTransferReferencePadWidth()).thenReturn(2);
		when(repository.findByNameForUpdate(anyString()))
				.thenReturn(Optional.of(NumberSequence.builder().name("x").currentValue(1233).build()));
		when(repository.saveAndFlush(any(NumberSequence.class))).thenAnswer(i -> i.getArgument(0));

		var reference = service.nextTelegraphicTransferReference();

		assertThat(reference).matches("\\d{6}INNTT1234");
	}
}
