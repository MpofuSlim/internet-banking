package zw.co.innbucks.online.banking.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import zw.co.innbucks.core.dto.TransactionDto;

import static org.assertj.core.api.Assertions.assertThat;

class WalletLegVerdictTest {

	private static final String CONSENT = "consent-123";

	private static TransactionDto answer(String code, String upstreamReference) {
		return TransactionDto.builder().responseCode(code).upstreamReference(upstreamReference).build();
	}

	// The consent itself, or the executed transaction id <consentId>.<epoch>.
	@ParameterizedTest(name = "{0} about {1} => {2}")
	@CsvSource({
			"000, consent-123, PAID",
			"000, consent-123.1730800000, PAID",
			"006, consent-123, DECLINED",
			"006, consent-123.1730800000, DECLINED"})
	void aDefinitiveAnswerAboutThisConsentIsAVerdict(String code, String reference, WalletLegVerdict expected) {
		assertThat(WalletLegVerdict.of(answer(code, reference), CONSENT)).isEqualTo(expected);
	}

	@ParameterizedTest(name = "code {0}")
	@NullAndEmptySource
	@ValueSource(strings = {"009", "002", "004", "096", "09", " ", "00", "06"})
	void anyOtherCodeIsInProgress(String code) {
		assertThat(WalletLegVerdict.of(answer(code, CONSENT), CONSENT)).isEqualTo(WalletLegVerdict.IN_PROGRESS);
	}

	// Not found is never a failure here, unlike a ZIPIT or utility enquiry: a consent that has not executed yet
	// may still execute.
	@Test
	void notFoundIsInProgress() {
		assertThat(WalletLegVerdict.of(answer(ResponseCodes.TRAN_ORIGINAL_NOT_FOUND, CONSENT), CONSENT))
				.isEqualTo(WalletLegVerdict.IN_PROGRESS);
	}

	// Bulk lines share one reference: an answer that does not prove it is about THIS consent may be a sibling's.
	@ParameterizedTest(name = "{0} about [{1}]")
	@CsvSource({
			"000, consent-999",
			"000, consent-1234",
			"000, consent-123x",
			"000, OBBP-SHARED-REF",
			"000, ''",
			"000, ",
			"006, consent-999.1730800000",
			"006, ",
			"006, xconsent-123"})
	void anUnprovenVerdictIsNoVerdict(String code, String reference) {
		assertThat(WalletLegVerdict.of(answer(code, reference), CONSENT)).isEqualTo(WalletLegVerdict.IN_PROGRESS);
	}

	@ParameterizedTest(name = "consent [{0}]")
	@NullAndEmptySource
	@ValueSource(strings = {" "})
	void noConsentIdMeansNoVerdict(String consentId) {
		assertThat(WalletLegVerdict.of(answer("000", consentId), consentId)).isEqualTo(WalletLegVerdict.IN_PROGRESS);
	}

	@Test
	void noResponseIsInProgress() {
		assertThat(WalletLegVerdict.of(null, CONSENT)).isEqualTo(WalletLegVerdict.IN_PROGRESS);
	}
}
