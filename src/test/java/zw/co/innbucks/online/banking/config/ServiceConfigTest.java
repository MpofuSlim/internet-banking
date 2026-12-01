package zw.co.innbucks.online.banking.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Defaults that other code leans on without checking. The reversal lists are the case that bit: they
 * had none, so an environment that did not set them handed the reversal sweep a null, and it threw on
 * every failed bank-to-wallet transfer instead of deciding anything about it.
 */
class ServiceConfigTest {

	@Test
	void reversalCodeListsAreEmptyRatherThanMissingWhenNotConfigured() {
		ServiceConfig config = new ServiceConfig();

		assertThat(config.getReverseDebitOnlyResponseCodes()).isNotNull().isEmpty();
		assertThat(config.getReverseCreditResponseCodes()).isNotNull().isEmpty();
		assertThat(config.getReversalFinalResponseCodes()).isNotNull().isEmpty();
	}

	// A credit that never answered has no code at all, and a reversal that came back without one has none
	// either. The jobs ask the lists about those too, so an empty default must answer "no" rather than throw:
	// List.of() throws on contains(null), which put an error in the log for every such transfer, every cycle.
	@Test
	void anUnconfiguredReversalListCanBeAskedAboutAMissingCode() {
		ServiceConfig config = new ServiceConfig();

		assertThat(config.getReverseDebitOnlyResponseCodes().contains(null)).isFalse();
		assertThat(config.getReverseCreditResponseCodes().contains(null)).isFalse();
		assertThat(config.getReversalFinalResponseCodes().contains(null)).isFalse();
	}

	// Giving a wallet debit back posts a reversal to the wallet platform, which has to support one first.
	// So it ships off, and with no bank answer trusted to mean "definitely not credited".
	@Test
	void theWalletGiveBackShipsOffAndTrustsNoBankAnswerUntilToldTo() {
		ServiceConfig config = new ServiceConfig();

		assertThat(config.isWalletDebitReversalEnabled()).isFalse();
		assertThat(config.getReverseWalletDebitResponseCodes()).isNotNull().isEmpty();
		// a bank reply with no code is not on the list either, and asking must not throw
		assertThat(config.getReverseWalletDebitResponseCodes().contains(null)).isFalse();
	}

	// Handing a batch entry's money back is a payout from the bank's pool, which the bank has to accept first.
	// So it ships off, with no bank answer trusted to mean "definitely not paid" — and the empty list must
	// answer "no" about a reply that carries no code, not throw.
	@Test
	void aBatchEntrysRefundShipsOffAndTrustsNoBankAnswerUntilToldTo() {
		ServiceConfig config = new ServiceConfig();

		assertThat(config.isBulkEntryRefundEnabled()).isFalse();
		assertThat(config.getBulkEntryRefundResponseCodes()).isNotNull().isEmpty();
		assertThat(config.getBulkEntryRefundResponseCodes().contains(null)).isFalse();
	}

	// Holding a transfer the bank never answered asks nothing new of any upstream, and not holding it tells a
	// customer "failed" about money that may have moved. So it is on unless someone turns it off.
	@Test
	void aTransferTheBankNeverAnsweredIsHeldUnlessToldNotTo() {
		assertThat(new ServiceConfig().isUnansweredTransferHoldEnabled()).isTrue();
	}

	// A second leg that was never handed to its upstream cannot have happened, so giving the first leg back needs
	// nobody's answer and asks nothing new of anyone. Leaving it out is how a customer stayed debited for a
	// transfer shown as failed. So it is on unless someone turns it off.
	@Test
	void aSecondLegThatWasNeverSentGivesTheFirstBackUnlessToldNotTo() {
		assertThat(new ServiceConfig().isUnsentSecondLegGiveBackEnabled()).isTrue();
	}

}
