package zw.co.innbucks.online.banking.template;

import org.junit.jupiter.api.Test;
import zw.co.innbucks.online.banking.util.HeldWalletState;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards the Unconfirmed Payments screen against a held state it has no words for.
 * <p>
 * WHY THIS EXISTS. The server says which state a row is in ({@code HeldWalletState}); the screen's script
 * holds, per state, where the officer must look and what each answer will do. A state added on the server
 * and not there opens no settle dialog at all — the script answers "this payment is no longer awaiting an
 * outcome" — so the payment can be seen in the queue and never settled. Nothing in the build runs the
 * script, so that mistake compiles and passes every other test.
 */
class HeldStateWordingTest {

	private static final Path SCRIPT =
			Path.of("src/main/resources/static/js/controllers/backoffice/transactions/wallet-outcomes.js");

	@Test
	void theSettleScreenWordsEveryHeldState() throws IOException {
		String script = Files.readString(SCRIPT);

		for (HeldWalletState state : HeldWalletState.values()) {
			assertThat(script)
					.as("SETTLE_WORDING in wallet-outcomes.js needs an entry for %s", state)
					.containsPattern("(?m)^    " + state.name() + ": \\{$");
		}
	}
}
