package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.dto.enums.ExtendedTypeDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.rest.client.BankersRealmClient;
import zw.co.innbucks.core.util.TransactionUtil;
import zw.co.innbucks.core.util.Util;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.OverdraftFacilityDetailsDto;
import zw.co.innbucks.online.banking.domain.model.Invoice;
import zw.co.innbucks.online.banking.domain.model.Participant;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OverdraftFacilityServiceImplTest {

	@Mock private BankersRealmClient bankClient;
	@Mock private ServiceConfig      serviceConfig;

	private OverdraftFacilityServiceImpl service;

	@BeforeEach
	void setUp() {
		service = new OverdraftFacilityServiceImpl(bankClient, serviceConfig);
	}

	private static TransactionDto detailsResponse(OverdraftFacilityDetailsDto details) {
		var response = new TransactionDto();
		response.setAdditionalData(new HashMap<>(Map.of(OverdraftFacilityServiceImpl.DETAILS_KEY, details)));
		return response;
	}

	@Nested
	class SyncSupplierLimit {

		private Participant supplier() {
			return Participant.builder()
					.name("Acme Corp")
					.bankClientId("BC1")
					.bankLimitId("BL1")
					.bankLimitRefNo("BR1")
					.discountingSupplierLimit(new BigDecimal("1500.00"))
					.discountingSupplierLimitExpiry(LocalDate.of(2026, 12, 31))
					.build();
		}

		@Test
		void successReturnsLimitReferenceAndSendsAmountInCents() {
			var response = detailsResponse(OverdraftFacilityDetailsDto.builder().limitId("LIM1").build());
			when(serviceConfig.getOverdraftFacilityLimitCurrency()).thenReturn("USD");
			when(bankClient.postTransaction(any(TransactionDto.class))).thenReturn(response);

			try (MockedStatic<TransactionUtil> util = mockStatic(TransactionUtil.class)) {
				util.when(TransactionUtil::getStan).thenReturn("STAN1");
				util.when(() -> TransactionUtil.isSuccessful(response)).thenReturn(true);

				var result = service.syncSupplierLimit(supplier());

				assertThat(result.getLimitId()).isEqualTo("LIM1");
			}

			var captor = ArgumentCaptor.forClass(TransactionDto.class);
			org.mockito.Mockito.verify(bankClient).postTransaction(captor.capture());
			var sent = captor.getValue();
			assertThat(sent.getExtendedType()).isEqualTo(ExtendedTypeDto.OVERDRAFT_LIMIT);
			assertThat(sent.getCurrency()).isEqualTo(Currency.USD);
			// BR divides by 100 at the proc boundary — amount rides in cents
			assertThat(sent.getAmount()).isEqualByComparingTo(new BigDecimal("150000.00"));
		}

		@Test
		void bankRejectionThrowsValidationExceptionWithBankMessage() {
			var response = new TransactionDto();
			response.setResponseCode("XX");
			response.setResponseDescription("limit ceiling exceeded");
			when(serviceConfig.getOverdraftFacilityLimitCurrency()).thenReturn("USD");
			when(bankClient.postTransaction(any(TransactionDto.class))).thenReturn(response);

			try (MockedStatic<TransactionUtil> util = mockStatic(TransactionUtil.class)) {
				util.when(TransactionUtil::getStan).thenReturn("STAN1");
				util.when(() -> TransactionUtil.isSuccessful(response)).thenReturn(false);

				assertThatThrownBy(() -> service.syncSupplierLimit(supplier()))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("limit ceiling exceeded");
			}
		}

		@Test
		void successWithoutLimitReferenceThrows() {
			// BR accepted the call but returned no facility reference — treated as a failure
			var response = detailsResponse(OverdraftFacilityDetailsDto.builder().limitId("  ").build());
			when(serviceConfig.getOverdraftFacilityLimitCurrency()).thenReturn("USD");
			when(bankClient.postTransaction(any(TransactionDto.class))).thenReturn(response);

			try (MockedStatic<TransactionUtil> util = mockStatic(TransactionUtil.class)) {
				util.when(TransactionUtil::getStan).thenReturn("STAN1");
				util.when(() -> TransactionUtil.isSuccessful(response)).thenReturn(true);

				assertThatThrownBy(() -> service.syncSupplierLimit(supplier()))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("did not return the facility limit reference");
			}
		}
	}

	@Nested
	class Disburse {

		@Test
		void buildsDisbursementRequestFromInvoice() {
			var invoice = new Invoice();
			invoice.setInvoiceNumber("INV1");
			invoice.setAmount(new BigDecimal("200.00"));
			invoice.setCurrency(Currency.USD);
			invoice.setDueDate(LocalDate.of(2026, 6, 30));
			invoice.setReference("REF1");
			invoice.setSettlementAccount("ACC1");
			invoice.setExternalReference("APP1");
			invoice.setLoanAccount("LOAN1");
			invoice.setExternalStatus("SANCTIONED");

			var supplier = Participant.builder().bankClientId("BC1").build();
			var brResponse = new TransactionDto();
			when(bankClient.postTransaction(any(TransactionDto.class))).thenReturn(brResponse);

			var result = service.disburse(invoice, supplier);

			assertThat(result).isSameAs(brResponse);
			var captor = ArgumentCaptor.forClass(TransactionDto.class);
			org.mockito.Mockito.verify(bankClient).postTransaction(captor.capture());
			var sent = captor.getValue();
			assertThat(sent.getExtendedType()).isEqualTo(ExtendedTypeDto.DISBURSEMENT);
			assertThat(sent.getCurrency()).isEqualTo(Currency.USD);
			assertThat(sent.getDestinationAccount()).isEqualTo("ACC1");
			assertThat(sent.getAmount()).isEqualByComparingTo(new BigDecimal("20000.00"));
		}

		/**
		 * D4 (2026-09-16): BR deducts ONE flat percent at sanction and returns the balance. The percent is
		 * the pricing snapshot the supplier was quoted (discount + fee over the amount), and the expected
		 * net rides with it so the integration can refuse a balance that differs from what was shown.
		 */
		@Test
		void sendsTheQuotedChargeAsOnePercentAndTheExpectedNet() {
			var invoice = new Invoice();
			invoice.setInvoiceNumber("INV1");
			invoice.setAmount(new BigDecimal("1500.00"));
			invoice.setDiscountAmount(new BigDecimal("21.70"));
			invoice.setFeeAmount(new BigDecimal("37.50"));
			invoice.setCurrency(Currency.USD);
			invoice.setDueDate(LocalDate.of(2026, 10, 30));
			invoice.setReference("REF1");
			invoice.setSettlementAccount("ACC1");
			invoice.setLoanAccount("010060137450001");
			when(bankClient.postTransaction(any(TransactionDto.class))).thenReturn(new TransactionDto());

			service.disburse(invoice, Participant.builder().bankClientId("BC1").build());

			var captor = ArgumentCaptor.forClass(TransactionDto.class);
			org.mockito.Mockito.verify(bankClient).postTransaction(captor.capture());
			var details = (zw.co.innbucks.online.banking.domain.dto.OverdraftFacilityDetailsDto)
					captor.getValue().getAdditionalData().get(OverdraftFacilityServiceImpl.DETAILS_KEY);
			// (21.70 + 37.50) / 1500 = 3.9466…% → 3.95; 1500 − 1500 × 3.95% = 1440.75
			assertThat(details.getUpfrontChargePercent()).isEqualByComparingTo("3.95");
			assertThat(details.getExpectedNet()).isEqualByComparingTo("1440.75");
			assertThat(details.getLoanAccountId()).isEqualTo("010060137450001");
		}

		/** A rate-less invoice (enabled before rates were mandatory) charges nothing, not an invented figure. */
		@Test
		void rateLessInvoiceChargesZero() {
			var invoice = new Invoice();
			invoice.setAmount(new BigDecimal("200.00"));
			invoice.setCurrency(Currency.USD);
			invoice.setDueDate(LocalDate.of(2026, 6, 30));
			invoice.setReference("REF1");
			invoice.setSettlementAccount("ACC1");

			assertThat(OverdraftFacilityServiceImpl.upfrontChargePercent(invoice)).isEqualByComparingTo("0");
			assertThat(OverdraftFacilityServiceImpl.expectedNet(new BigDecimal("200.00"), BigDecimal.ZERO))
					.isEqualByComparingTo("200.00");
		}
	}

	@Nested
	class ReadDetails {

		@Test
		void nullResponseIsEmpty() {
			assertThat(service.readDetails(null)).isEmpty();
		}

		@Test
		void nullAdditionalDataIsEmpty() {
			assertThat(service.readDetails(new TransactionDto())).isEmpty();
		}

		@Test
		void directDtoIsReturned() {
			var details = OverdraftFacilityDetailsDto.builder().limitId("LIM1").build();
			assertThat(service.readDetails(detailsResponse(details))).contains(details);
		}

		@Test
		void feignLinkedHashMapIsDeserialized() {
			// over Feign the payload arrives as a LinkedHashMap, not the concrete DTO
			var response = new TransactionDto();
			response.setAdditionalData(new HashMap<>(Map.of(
					OverdraftFacilityServiceImpl.DETAILS_KEY, new LinkedHashMap<String, Object>())));
			var expected = OverdraftFacilityDetailsDto.builder().limitId("LIM9").build();

			try (MockedStatic<Util> util = mockStatic(Util.class)) {
				util.when(() -> Util.fromJsonMap(any(LinkedHashMap.class), eq(OverdraftFacilityDetailsDto.class)))
						.thenReturn(expected);
				assertThat(service.readDetails(response)).contains(expected);
			}
		}
	}
}
