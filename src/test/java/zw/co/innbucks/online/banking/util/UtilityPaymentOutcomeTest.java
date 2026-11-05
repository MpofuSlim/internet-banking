package zw.co.innbucks.online.banking.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.model.Transaction;

import static org.assertj.core.api.Assertions.assertThat;

class UtilityPaymentOutcomeTest {

	private static Transaction payment(TranType type, TranStatus status, String code) {
		return Transaction.builder().type(type).extendedType(ExtendedType.PAYMENT).status(status).responseCode(code)
				.build();
	}

	@Test
	void aProcessingUtilityPaymentInProgressIsHeld() {
		assertThat(UtilityPaymentOutcome.isHeld(payment(TranType.UTILITY, TranStatus.PROCESSING, "009"))).isTrue();
	}

	// Only a stored three-char "009" is the hold: the dispatch writes "009" for every answer that holds.
	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"09", "096", "000", "025", "006"})
	void anyOtherCodeIsNotHeld(String code) {
		assertThat(UtilityPaymentOutcome.isHeld(payment(TranType.UTILITY, TranStatus.PROCESSING, code))).isFalse();
	}

	// "096" is the aggregator not knowing, so it holds the payment as "009" does; every other answer is final.
	@ParameterizedTest
	@ValueSource(strings = {"009", "096"})
	void anUnknownOutcomeAtDispatchHolds(String code) {
		assertThat(UtilityPaymentOutcome.holdsOnDispatch(code)).isTrue();
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"09", "000", "025", "006", "004"})
	void anyOtherAnswerAtDispatchIsFinal(String code) {
		assertThat(UtilityPaymentOutcome.holdsOnDispatch(code)).isFalse();
	}

	@Test
	void aFinishedPaymentOrATransferIsNotHeld() {
		assertThat(UtilityPaymentOutcome.isHeld(payment(TranType.UTILITY, TranStatus.COMPLETED, "009"))).isFalse();
		assertThat(UtilityPaymentOutcome.isHeld(payment(TranType.TRANSFER, TranStatus.PROCESSING, "009"))).isFalse();
		assertThat(UtilityPaymentOutcome.isHeld(null)).isFalse();
	}
}
