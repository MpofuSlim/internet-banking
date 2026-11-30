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

}
