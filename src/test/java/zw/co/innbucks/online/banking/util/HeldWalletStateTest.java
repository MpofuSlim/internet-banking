package zw.co.innbucks.online.banking.util;

import org.junit.jupiter.api.Test;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.Transaction;

import static org.assertj.core.api.Assertions.assertThat;

class HeldWalletStateTest {

	private static Transaction held(ExtendedType type, String creditCode) {
		return Transaction.builder().extendedType(type).status(TranStatus.PROCESSING).responseCode("009")
				.creditResponseCode(creditCode).build();
	}

	@Test
	void aBankToWalletIsAwaitingItsWalletCreditWhateverItsCreditCodeSays() {
		assertThat(HeldWalletState.of(held(ExtendedType.BANK_TO_WALLET, "009")))
				.isEqualTo(HeldWalletState.WALLET_CREDIT_UNCONFIRMED);
		assertThat(HeldWalletState.of(held(ExtendedType.BANK_TO_WALLET, null)))
				.isEqualTo(HeldWalletState.WALLET_CREDIT_UNCONFIRMED);
		assertThat(HeldWalletState.WALLET_CREDIT_UNCONFIRMED.getLabel()).isEqualTo("Wallet credit not confirmed");
	}

	@Test
	void aWalletToBankIsAwaitingItsWalletDebitUntilItsBankCreditIsClaimed() {
		assertThat(HeldWalletState.of(held(ExtendedType.WALLET_TO_BANK, null)))
				.isEqualTo(HeldWalletState.WALLET_DEBIT_UNCONFIRMED);
		assertThat(HeldWalletState.WALLET_DEBIT_UNCONFIRMED.getLabel()).isEqualTo("Wallet debit not confirmed");
	}

	@Test
	void aWalletToBankWhoseBankCreditIsClaimedIsAwaitingTheBank() {
		assertThat(HeldWalletState.of(held(ExtendedType.WALLET_TO_BANK, "009")))
				.isEqualTo(HeldWalletState.BANK_CREDIT_UNCONFIRMED);
		assertThat(HeldWalletState.BANK_CREDIT_UNCONFIRMED.getLabel()).isEqualTo("Bank credit not confirmed");
	}

	@Test
	void aHeldUtilityPaymentIsAwaitingTheProvider() {
		var payment = Transaction.builder().type(zw.co.innbucks.online.banking.domain.enums.TranType.UTILITY)
				.extendedType(ExtendedType.PAYMENT).status(TranStatus.PROCESSING).responseCode("009").build();
		assertThat(HeldWalletState.of(payment)).isEqualTo(HeldWalletState.UTILITY_PAYMENT_UNCONFIRMED);
		assertThat(HeldWalletState.UTILITY_PAYMENT_UNCONFIRMED.getLabel()).isEqualTo("Utility payment not confirmed");
		payment.setResponseCode("096");
		assertThat(HeldWalletState.of(payment)).isNull();
	}

	@Test
	void aLineThatIsNotHeldHasNoState() {
		assertThat(HeldWalletState.of(null)).isNull();
		var settled = held(ExtendedType.BANK_TO_WALLET, "000");
		settled.setStatus(TranStatus.COMPLETED);
		assertThat(HeldWalletState.of(settled)).isNull();
		var zipit = held(ExtendedType.ZIPIT, null);
		assertThat(HeldWalletState.of(zipit)).isNull();
	}
}
