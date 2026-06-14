package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.BrDiscountingDetailsDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateInvoiceDiscountingDto;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.repository.ParticipantRepository;
import zw.co.innbucks.online.banking.service.BankersRealmDiscountingService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ParticipantServiceImplTest {

	@Mock private ParticipantRepository repository;
	@Mock private BankersRealmDiscountingService bankersRealmDiscountingService;

	private ParticipantServiceImpl service;

	@BeforeEach
	void setUp() {
		service = new ParticipantServiceImpl(repository, bankersRealmDiscountingService);
		MockSecurityContext.setDefaultUser();
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	private Participant supplier() {
		var participant = new Participant();
		participant.setId("client-1");
		participant.setName("ABC Holdings");
		participant.setActive(true);
		return participant;
	}

	// ─── BR-first supplier limit sync ────────────────────────────────────

	@Nested
	class UpdateInvoiceDiscountingConfig {

		@Test
		void limitRequiresBrClientId() {

			var participant = supplier();
			when(repository.findById("client-1")).thenReturn(Optional.of(participant));

			var request = new UpdateInvoiceDiscountingDto();
			request.setInvoiceDiscountingSupplierEnabled(true);
			request.setDiscountingSupplierLimit(new BigDecimal("100000"));

			assertThatThrownBy(() -> service.updateInvoiceDiscountingConfig("client-1", request))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("BR client ID is required");

			// BR-first: nothing persists when the sync precondition fails
			verify(repository, never()).saveAndFlush(any(Participant.class));
		}

		@Test
		void brFailureBlocksTheEntireSave() {

			var participant = supplier();
			participant.setBrClientId("012216");
			when(repository.findById("client-1")).thenReturn(Optional.of(participant));
			when(bankersRealmDiscountingService.syncSupplierLimit(any(Participant.class)))
					.thenThrow(new RuntimeException("BR unreachable"));

			var request = new UpdateInvoiceDiscountingDto();
			request.setInvoiceDiscountingSupplierEnabled(true);
			request.setDiscountingSupplierLimit(new BigDecimal("100000"));

			assertThatThrownBy(() -> service.updateInvoiceDiscountingConfig("client-1", request))
					.hasMessageContaining("BR unreachable");

			verify(repository, never()).saveAndFlush(any(Participant.class));
		}

		@Test
		void successfulSyncPersistsLimitAndBrIds() {

			var participant = supplier();
			participant.setBrClientId("012216");
			when(repository.findById("client-1")).thenReturn(Optional.of(participant));
			when(repository.saveAndFlush(any(Participant.class))).thenAnswer(i -> i.getArgument(0));
			when(bankersRealmDiscountingService.syncSupplierLimit(any(Participant.class)))
					.thenReturn(BrDiscountingDetailsDto.builder().limitId("123").limitRefNo("9").build());

			var request = new UpdateInvoiceDiscountingDto();
			request.setInvoiceDiscountingSupplierEnabled(true);
			request.setDiscountingSupplierLimit(new BigDecimal("100000"));

			var saved = service.updateInvoiceDiscountingConfig("client-1", request);

			assertThat(saved.getBrLimitId()).isEqualTo("123");
			assertThat(saved.getBrLimitRefNo()).isEqualTo("9");
			assertThat(saved.getDiscountingSupplierLimit()).isEqualByComparingTo("100000");
		}

		@Test
		void debtorOnlyChangeDoesNotTouchBr() {

			var participant = supplier();
			participant.setBrClientId("012216");
			participant.setInvoiceDiscountingSupplierEnabled(true);
			participant.setDiscountingSupplierLimit(new BigDecimal("100000"));
			participant.setBrLimitId("123"); // facility already registered
			when(repository.findById("client-1")).thenReturn(Optional.of(participant));
			when(repository.saveAndFlush(any(Participant.class))).thenAnswer(i -> i.getArgument(0));

			var request = new UpdateInvoiceDiscountingDto();
			request.setInvoiceDiscountingSupplierEnabled(true);
			request.setDiscountingSupplierLimit(new BigDecimal("100000")); // unchanged
			request.setBrClientId("012216");                               // unchanged
			request.setInvoiceDiscountingDebtorEnabled(true);              // the only change

			service.updateInvoiceDiscountingConfig("client-1", request);

			verify(bankersRealmDiscountingService, never()).syncSupplierLimit(any(Participant.class));
		}

		@Test
		void capturedBrClientIdTriggersResyncOfExistingLimit() {

			var participant = supplier();
			participant.setInvoiceDiscountingSupplierEnabled(true);
			participant.setDiscountingSupplierLimit(new BigDecimal("100000"));
			when(repository.findById(anyString())).thenReturn(Optional.of(participant));
			when(repository.saveAndFlush(any(Participant.class))).thenAnswer(i -> i.getArgument(0));
			when(bankersRealmDiscountingService.syncSupplierLimit(any(Participant.class)))
					.thenReturn(BrDiscountingDetailsDto.builder().limitId("55").limitRefNo("1").build());

			var request = new UpdateInvoiceDiscountingDto();
			request.setInvoiceDiscountingSupplierEnabled(true);
			request.setDiscountingSupplierLimit(new BigDecimal("100000"));
			request.setBrClientId("012216"); // newly captured — facility must now register in BR

			var saved = service.updateInvoiceDiscountingConfig("client-1", request);

			assertThat(saved.getBrClientId()).isEqualTo("012216");
			assertThat(saved.getBrLimitId()).isEqualTo("55");
		}
	}
}
