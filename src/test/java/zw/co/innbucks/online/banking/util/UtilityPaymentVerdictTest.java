package zw.co.innbucks.online.banking.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import zw.co.innbucks.core.dto.TransactionDto;

import static org.assertj.core.api.Assertions.assertThat;

class UtilityPaymentVerdictTest {

	private static TransactionDto answer(String code) {
		return TransactionDto.builder().responseCode(code).build();
	}

	@ParameterizedTest(name = "{0} => {1}")
	@CsvSource({
			"000, PAID",
			"009, IN_PROGRESS",
			"025, NOT_FOUND",
			"096, UNRESOLVED",
			"006, DECLINED",
			"051, DECLINED",
			"004, IN_PROGRESS",
			"09, DECLINED"})
	void theOuterCodeDecides(String code, UtilityPaymentVerdict expected) {
		assertThat(UtilityPaymentVerdict.of(answer(code))).isEqualTo(expected);
	}

	@Test
	void notFoundIsTheNamedCode() {
		assertThat(UtilityPaymentVerdict.of(answer(ResponseCodes.TRAN_ORIGINAL_NOT_FOUND)))
				.isEqualTo(UtilityPaymentVerdict.NOT_FOUND);
	}

	@ParameterizedTest(name = "code [{0}]")
	@NullAndEmptySource
	@ValueSource(strings = {" "})
	void noCodeMeansAskAgain(String code) {
		assertThat(UtilityPaymentVerdict.of(answer(code))).isEqualTo(UtilityPaymentVerdict.IN_PROGRESS);
	}

	@Test
	void noResponseMeansAskAgain() {
		assertThat(UtilityPaymentVerdict.of(null)).isEqualTo(UtilityPaymentVerdict.IN_PROGRESS);
	}
}
