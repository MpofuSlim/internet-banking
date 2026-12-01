package zw.co.innbucks.online.banking.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.model.Transaction;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A transfer that is one request to one upstream, sent and never answered, is held — and only that. These
 * are the lines between it and everything it must not be mistaken for: a dispatch still in flight, the
 * bank's own answer, and the rails that settle their own unknowns.
 */
class SingleLegOutcomeTest {

	private static Transaction transfer(ExtendedType type) {
		return Transaction.builder().type(TranType.TRANSFER).extendedType(type).sourceAccount("1000000001")
				.status(TranStatus.PROCESSING).responseCode("009").processed(LocalDateTime.now()).build();
	}

	@ParameterizedTest
	@EnumSource(value = ExtendedType.class, names = {"INTERNAL", "OWN_ACCOUNT", "RTGS"})
	void aTransferSentAsOneRequestAndNeverAnsweredIsHeld(ExtendedType type) {
		assertThat(SingleLegOutcome.appliesTo(transfer(type))).isTrue();
		assertThat(SingleLegOutcome.isHeld(transfer(type))).isTrue();
	}

	// Each of these has its own way of finding out: a wallet crossing is two legs (WalletLegOutcome), a ZIPIT
	// is the reconciliation poller's, a telegraphic transfer is never sent from here.
	@ParameterizedTest
	@EnumSource(value = ExtendedType.class, names = {"BANK_TO_WALLET", "WALLET_TO_BANK", "ZIPIT", "TELEGRAPHIC", "PAYMENT"})
	void noOtherKindOfTransferIsThisClasss(ExtendedType type) {
		assertThat(SingleLegOutcome.appliesTo(transfer(type))).isFalse();
		assertThat(SingleLegOutcome.isHeld(transfer(type))).isFalse();
	}

	@Test
	void aUtilityPaymentIsNeverThisClasss() {
		var payment = transfer(ExtendedType.INTERNAL);
		payment.setType(TranType.UTILITY);

		assertThat(SingleLegOutcome.appliesTo(payment)).isFalse();
		assertThat(SingleLegOutcome.isHeld(payment)).isFalse();
	}

	// PROCESSING is also what a dispatch still waiting on the bank looks like. The dispatch stamps processed
	// only once the answer, or the lack of one, is in.
	@Test
	void aDispatchStillInFlightIsNotHeld() {
		var inFlight = transfer(ExtendedType.INTERNAL);
		inFlight.setProcessed(null);

		assertThat(SingleLegOutcome.isHeld(inFlight)).isFalse();
	}

	// The bank ANSWERING "009" ends the transfer COMPLETED with that code, as it always has.
	@Test
	void aTransferTheBankAnsweredIsNotHeldWhateverItsCode() {
		var answered = transfer(ExtendedType.INTERNAL);
		answered.setStatus(TranStatus.COMPLETED);
		assertThat(SingleLegOutcome.isHeld(answered)).isFalse();

		var failed = transfer(ExtendedType.RTGS);
		failed.setStatus(TranStatus.ERROR);
		failed.setResponseCode("006");
		assertThat(SingleLegOutcome.isHeld(failed)).isFalse();

		var otherCode = transfer(ExtendedType.OWN_ACCOUNT);
		otherCode.setResponseCode("003");
		assertThat(SingleLegOutcome.isHeld(otherCode)).isFalse();
	}

	@Test
	void nothingIsHeldAboutNothing() {
		assertThat(SingleLegOutcome.appliesTo(null)).isFalse();
		assertThat(SingleLegOutcome.isHeld(null)).isFalse();
		assertThat(SingleLegOutcome.sentToWallet(null)).isFalse();
		assertThat(SingleLegOutcome.appliesTo(Transaction.builder().type(TranType.TRANSFER).build())).isFalse();
	}

	// Whose records hold the answer follows where the dispatch sent the request: an internal transfer or an
	// RTGS paid FROM a wallet goes to the wallet platform, everything else to the bank.
	@Test
	void theAnswerIsWithTheWalletPlatformOnlyForATransferPaidFromAWallet() {
		var fromBank = transfer(ExtendedType.INTERNAL);
		assertThat(SingleLegOutcome.sentToWallet(fromBank)).isFalse();

		var walletToWallet = transfer(ExtendedType.INTERNAL);
		walletToWallet.setSourceAccount("2001000002");
		assertThat(SingleLegOutcome.sentToWallet(walletToWallet)).isTrue();

		var rtgsFromWallet = transfer(ExtendedType.RTGS);
		rtgsFromWallet.setSourceAccount("2001000002");
		assertThat(SingleLegOutcome.sentToWallet(rtgsFromWallet)).isTrue();

		// An own-account transfer is always the bank's, whatever the account number looks like.
		var ownAccount = transfer(ExtendedType.OWN_ACCOUNT);
		ownAccount.setSourceAccount("2001000002");
		assertThat(SingleLegOutcome.sentToWallet(ownAccount)).isFalse();
	}
}
