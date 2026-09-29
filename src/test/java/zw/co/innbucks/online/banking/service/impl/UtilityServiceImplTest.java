package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.core.dto.enums.ExtendedTypeDto;
import zw.co.innbucks.core.dto.enums.MessageType;
import zw.co.innbucks.core.dto.enums.TransactionTypeDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.rest.client.UtilityAggregatorClient;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The wire shapes the aggregator's ZIMRA handler keys on. The browser never chooses these: a client's
 * verify is the same AUTH / ACCOUNT_INQUIRY / product NONE call the back-office lookup makes, and a
 * registration is ADMIN / SIGN_UP with exactly the accounts passed.
 */
@ExtendWith(MockitoExtension.class)
class UtilityServiceImplTest {

	@Mock private UtilityAggregatorClient aggregator;

	private TransactionDto sent() {
		var captor = ArgumentCaptor.forClass(TransactionDto.class);
		verify(aggregator).postTransaction(captor.capture());
		return captor.getValue();
	}

	@Test
	void verifyTaxpayerIsAnAuthInquiryWithProviderAndProductFixedServerSide() {
		var service = new UtilityServiceImpl(aggregator);
		when(aggregator.postTransaction(any())).thenReturn(TransactionDto.builder().responseCode("000").build());

		service.verifyTaxpayer(" 1001129313 ");

		var dto = sent();
		assertThat(dto.getMessageType()).isEqualTo(MessageType.AUTH);
		assertThat(dto.getTransactionType()).isEqualTo(TransactionTypeDto.UTILITY);
		assertThat(dto.getExtendedType()).isEqualTo(ExtendedTypeDto.ACCOUNT_INQUIRY);
		assertThat(dto.getProvider()).isEqualTo("ZIMRA");
		assertThat(dto.getProviderProduct()).isEqualTo("NONE");
		assertThat(dto.getDestinationAccount()).isEqualTo("1001129313");
	}

	@Test
	void registerTaxpayerAccountsIsAnAdminSignUpCarryingExactlyTheAccountsGiven() {
		var service = new UtilityServiceImpl(aggregator);
		when(aggregator.postTransaction(any())).thenReturn(TransactionDto.builder().responseCode("000").build());
		var accounts = List.of(Map.of("accountNumber", "1000000002", "currency", "ZWG"));

		service.registerTaxpayerAccounts("1001129313", accounts);

		var dto = sent();
		assertThat(dto.getMessageType()).isEqualTo(MessageType.ADMIN);
		assertThat(dto.getExtendedType()).isEqualTo(ExtendedTypeDto.SIGN_UP);
		assertThat(dto.getProvider()).isEqualTo("ZIMRA");
		assertThat(dto.getProviderProduct()).isEqualTo("DOMESTIC_TAX");
		assertThat(dto.getDestinationAccount()).isEqualTo("1001129313");
		assertThat(dto.getAdditionalData()).containsEntry("ACCOUNTS", accounts);
	}

	@Test
	void blankInputsNeverReachTheAggregator() {
		var service = new UtilityServiceImpl(aggregator);

		assertThatThrownBy(() -> service.verifyTaxpayer(" ")).isInstanceOf(ValidationException.class);
		assertThatThrownBy(() -> service.registerTaxpayerAccounts("1001129313", List.of()))
				.isInstanceOf(ValidationException.class);
		verify(aggregator, never()).postTransaction(any());
	}
}
