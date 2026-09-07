package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.dto.profile.BalanceInquiryResponse;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;
import zw.co.innbucks.online.banking.repository.ClientAccountRepository;
import zw.co.innbucks.online.banking.service.CacheService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.support.MockSecurityContextExtension;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith({MockitoExtension.class, MockSecurityContextExtension.class})
class ClientAccountServiceImplTest {

	@Mock private ClientAccountRepository repository;
	@Mock private CacheService cacheService;
	@Mock private SystemSettingService systemSettingService;
	@Mock private TransactionService transactionService;
	@Mock private ClientFeatureService clientFeatureService;

	private ClientAccountServiceImpl service;

	@BeforeEach
	void setUp() {
		service = new ClientAccountServiceImpl(repository, cacheService, systemSettingService, transactionService,
				clientFeatureService);
	}

	@Nested
	@DisplayName("getClientAccounts()")
	class GetAccounts {

		@Test
		void excludingReadOnlyUsesFilteredRepo() {
			ClientAccount a = TestFixtures.clientAccount("1000000001", Currency.ZWG);
			when(repository.findAllByParticipantIdAndReadOnlyAccountIs(TestFixtures.PARTICIPANT_ID, false))
					.thenReturn(List.of(a));

			assertThat(service.getClientAccounts(TestFixtures.PARTICIPANT_ID, true))
					.containsExactly(a);
			verify(repository, never()).findAllByParticipantId(anyString());
		}

		@Test
		void notExcludingUsesFullList() {
			List<ClientAccount> all = TestFixtures.clientAccounts();
			when(repository.findAllByParticipantId(TestFixtures.PARTICIPANT_ID)).thenReturn(all);

			assertThat(service.getClientAccounts(TestFixtures.PARTICIPANT_ID, false))
					.containsExactlyElementsOf(all);
			verify(repository, never()).findAllByParticipantIdAndReadOnlyAccountIs(anyString(), eq(false));
		}
	}

	@Nested
	@DisplayName("post()")
	class Post {

		@Test
		void duplicateAccountThrows() {
			ClientAccount a = TestFixtures.clientAccount("1000000001", Currency.ZWG);
			when(repository.findFirstByParticipantIdAndAccountNumber(a.getParticipantId(), a.getAccountNumber()))
					.thenReturn(Optional.of(a));

			assertThatThrownBy(() -> service.post(a))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("already linked");
		}

		@Test
		void newAccountIsSaved() {
			ClientAccount a = TestFixtures.clientAccount("1000000001", Currency.ZWG);
			when(repository.findFirstByParticipantIdAndAccountNumber(a.getParticipantId(), a.getAccountNumber()))
					.thenReturn(Optional.empty());
			when(repository.saveAndFlush(a)).thenReturn(a);

			assertThat(service.post(a)).isSameAs(a);
		}
	}

	@Nested
	@DisplayName("getAccountBalance()")
	class Balance {

		@Test
		void missingAccountReturnsNotFoundDto() {
			when(repository.findFirstByParticipantIdAndId("client", "acc-missing"))
					.thenReturn(Optional.empty());

			BalanceInquiryResponse result = service.getAccountBalance("client", "acc-missing");

			assertThat(result.getResponseCode()).isEqualTo("04");
			verify(transactionService, never()).getAccountBalance(any());
		}

		@Test
		void existingAccountDelegatesToTransactionService() {
			ClientAccount a = TestFixtures.clientAccount("1000000001", Currency.ZWG);
			when(repository.findFirstByParticipantIdAndId("client", a.getId()))
					.thenReturn(Optional.of(a));
			BalanceInquiryResponse expected = BalanceInquiryResponse.builder().responseCode("00").build();
			when(transactionService.getAccountBalance(a)).thenReturn(expected);

			assertThat(service.getAccountBalance("client", a.getId())).isSameAs(expected);
		}
	}

	@Nested
	@DisplayName("unlinkAccount()")
	class Unlink {

		@Test
		void missingAccountThrows404() {
			when(repository.findById("unknown")).thenReturn(Optional.empty());
			assertThatThrownBy(() -> service.unlinkAccount("client", "unknown"))
					.isInstanceOf(ResponseStatusException.class);
		}

		@Test
		void accountFromDifferentClientThrows() {
			ClientAccount a = TestFixtures.clientAccount("1000000001", Currency.ZWG);
			when(repository.findById(a.getId())).thenReturn(Optional.of(a));

			assertThatThrownBy(() -> service.unlinkAccount("other-client", a.getId()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("does not belong");
		}

		@Test
		void validAccountIsSoftDeleted() {
			ClientAccount a = TestFixtures.clientAccount("1000000001", Currency.ZWG);
			when(repository.findById(a.getId())).thenReturn(Optional.of(a));
			when(repository.save(a)).thenReturn(a);

			service.unlinkAccount(TestFixtures.PARTICIPANT_ID, a.getId());

			assertThat(a.getDeleted()).isNotNull();
		}
	}

	@Nested
	@DisplayName("cash request eligibility")
	class CashRequestEligibility {

		private ClientAccount fullAccessAccount(Currency currency) {
			ClientAccount a = TestFixtures.clientAccount("1000000001", currency);
			a.setReadOnlyAccount(false);
			return a;
		}

		@Test
		void custodialAccountIsAlwaysEligible() {
			ClientAccount custodial = TestFixtures.clientAccount("1000000001", Currency.ZWG);
			custodial.setReadOnlyAccount(true);

			assertThat(service.isCashRequestEligible(custodial)).isTrue();
			// the baseline must hold with the widening OFF — this is the revert guarantee
			verify(clientFeatureService, never()).isEnabled(any(ClientFeature.class), anyString());
		}

		@Test
		void usdFullAccessAccountEligibleOnlyWhenWideningEnabled() {
			ClientAccount usd = fullAccessAccount(Currency.USD);
			when(clientFeatureService.isEnabled(ClientFeature.USD_CASH_REQUESTS, usd.getParticipantId()))
					.thenReturn(true);

			assertThat(service.isCashRequestEligible(usd)).isTrue();
		}

		@Test
		void usdFullAccessAccountRefusedWhenWideningDisabled() {
			ClientAccount usd = fullAccessAccount(Currency.USD);
			when(clientFeatureService.isEnabled(ClientFeature.USD_CASH_REQUESTS, usd.getParticipantId()))
					.thenReturn(false);

			assertThat(service.isCashRequestEligible(usd)).isFalse();
		}

		@Test
		void nonUsdFullAccessAccountNeverEligible() {
			ClientAccount zwg = fullAccessAccount(Currency.ZWG);

			assertThat(service.isCashRequestEligible(zwg)).isFalse();
			// short-circuits before the feature lookup — currency alone rules it out
			verify(clientFeatureService, never()).isEnabled(any(ClientFeature.class), anyString());
		}

		@Test
		void usdWalletAccountNeverEligibleEvenWithWideningOn() {
			// the widening covers FCA BANK accounts; wallets have their own rails
			ClientAccount wallet = fullAccessAccount(Currency.USD);
			wallet.setAccountType("WALLET");

			assertThat(service.isCashRequestEligible(wallet)).isFalse();
			verify(clientFeatureService, never()).isEnabled(any(ClientFeature.class), anyString());
		}

		@Test
		void readOnlyWalletAccountKeepsItsBaselineEligibility() {
			// the wallet exclusion applies to the WIDENING only — a read-only wallet was eligible
			// before this feature and must stay eligible (never reduce existing behaviour)
			ClientAccount custodialWallet = fullAccessAccount(Currency.USD);
			custodialWallet.setAccountType("WALLET");
			custodialWallet.setReadOnlyAccount(true);

			assertThat(service.isCashRequestEligible(custodialWallet)).isTrue();
		}

		@Test
		void accountListWidensToUsdQueryWhenEnabled() {
			ClientAccount usd = fullAccessAccount(Currency.USD);
			when(clientFeatureService.isEnabled(ClientFeature.USD_CASH_REQUESTS, "c")).thenReturn(true);
			when(repository.findAllCashRequestEligible("c", Currency.USD)).thenReturn(List.of(usd));

			assertThat(service.getCashRequestAccounts("c")).containsExactly(usd);
			verify(repository, never()).findAllByParticipantIdAndReadOnlyAccountIs(anyString(), eq(true));
		}

		@Test
		void accountListStaysCustodialOnlyWhenDisabled() {
			ClientAccount custodial = TestFixtures.clientAccount("1000000001", Currency.ZWG);
			custodial.setReadOnlyAccount(true);
			when(clientFeatureService.isEnabled(ClientFeature.USD_CASH_REQUESTS, "c")).thenReturn(false);
			when(repository.findAllByParticipantIdAndReadOnlyAccountIs("c", true)).thenReturn(List.of(custodial));

			assertThat(service.getCashRequestAccounts("c")).containsExactly(custodial);
			verify(repository, never()).findAllCashRequestEligible(anyString(), any(Currency.class));
		}

		@Test
		void hasCashRequestAccountsFollowsSameSplit() {
			when(clientFeatureService.isEnabled(ClientFeature.USD_CASH_REQUESTS, "on")).thenReturn(true);
			when(repository.existsCashRequestEligible("on", Currency.USD)).thenReturn(true);
			when(clientFeatureService.isEnabled(ClientFeature.USD_CASH_REQUESTS, "off")).thenReturn(false);
			when(repository.existsByParticipantIdAndReadOnlyAccountIsTrue("off")).thenReturn(false);

			assertThat(service.hasCashRequestAccounts("on")).isTrue();
			assertThat(service.hasCashRequestAccounts("off")).isFalse();
		}
	}

	@Nested
	@DisplayName("counts")
	class Flags {

		@Test
		void getNumberOfAccountsDelegates() {
			when(repository.countAllByParticipantId("c")).thenReturn(7L);
			assertThat(service.getNumberOfAccounts("c")).isEqualTo(7L);
		}
	}
}
