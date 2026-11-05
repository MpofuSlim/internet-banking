package zw.co.innbucks.online.banking.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.Transaction;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

import static org.assertj.core.api.Assertions.assertThat;

class WalletLegOutcomeTest {

	@Test
	void stillBeingProcessedIsInProgress() {
		assertThat(WalletLegOutcome.isInProgress("009")).isTrue();
	}

	// "09" is a definitive missing-configuration answer and "096" another rail's code: reading either as
	// in-progress would hold a line that has a verdict. "002" is an ordinary answer.
	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"002", "09", "096", "000", "004", "006", " ", "2", "9"})
	void everythingElseIsNotInProgress(String code) {
		assertThat(WalletLegOutcome.isInProgress(code)).isFalse();
	}

	@Test
	void aReadTimeoutMayHaveLeft() {
		assertThat(WalletLegOutcome.mayHaveLeft(
				new RuntimeException("Read timed out", new SocketTimeoutException("Read timed out")))).isTrue();
	}

	@Test
	void anUnrecognisedFailureMayHaveLeft() {
		assertThat(WalletLegOutcome.mayHaveLeft(new IllegalStateException("anything"))).isTrue();
	}

	@Test
	void aRequestThatNeverConnectedDidNotLeave() {
		assertThat(WalletLegOutcome.mayHaveLeft(new RuntimeException(new ConnectException("refused")))).isFalse();
		assertThat(WalletLegOutcome.mayHaveLeft(new RuntimeException(new UnknownHostException("veengu")))).isFalse();
		assertThat(WalletLegOutcome.mayHaveLeft(new RuntimeException(
				new RuntimeException(new NoRouteToHostException("no route"))))).isFalse();
	}

	private static Transaction row(TranStatus status, ExtendedType type, String responseCode) {
		return Transaction.builder().status(status).extendedType(type).responseCode(responseCode).build();
	}

	@ParameterizedTest
	@ValueSource(strings = {"BANK_TO_WALLET", "WALLET_TO_BANK"})
	void aWalletCrossingLeftProcessingWithAnInProgressCodeIsHeld(ExtendedType type) {
		assertThat(WalletLegOutcome.isHeld(row(TranStatus.PROCESSING, type, "009"))).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = {"BANK_TO_WALLET", "WALLET_TO_BANK"})
	void aWalletCrossingAnswered002IsNotHeld(ExtendedType type) {
		assertThat(WalletLegOutcome.isHeld(row(TranStatus.PROCESSING, type, "002"))).isFalse();
	}

	@Test
	void nothingElseIsHeld() {
		// mid-dispatch, or left by a crash: the row still carries whatever approval wrote, or nothing
		assertThat(WalletLegOutcome.isHeld(row(TranStatus.PROCESSING, ExtendedType.BANK_TO_WALLET, null))).isFalse();
		assertThat(WalletLegOutcome.isHeld(row(TranStatus.PROCESSING, ExtendedType.BANK_TO_WALLET, "00"))).isFalse();
		assertThat(WalletLegOutcome.isHeld(row(TranStatus.PROCESSING, ExtendedType.WALLET_TO_BANK, "003"))).isFalse();
		assertThat(WalletLegOutcome.isHeld(row(TranStatus.PROCESSING, ExtendedType.WALLET_TO_BANK, "09"))).isFalse();
		// a ZIPIT in flight on 009 belongs to the reconciliation poller
		assertThat(WalletLegOutcome.isHeld(row(TranStatus.PROCESSING, ExtendedType.ZIPIT, "009"))).isFalse();
		// a finished line keeps its code but is no longer held
		assertThat(WalletLegOutcome.isHeld(row(TranStatus.COMPLETED, ExtendedType.BANK_TO_WALLET, "009"))).isFalse();
		assertThat(WalletLegOutcome.isHeld(null)).isFalse();
	}
}
