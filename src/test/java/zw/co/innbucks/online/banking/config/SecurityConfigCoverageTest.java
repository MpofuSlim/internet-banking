package zw.co.innbucks.online.banking.config;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Lock-in test for SecurityConfig path coverage. The new attachment endpoints
 * ({@code /api/client/attachments/**}, {@code /api/back-office/attachments/**}) are
 * protected by the existing {@code /api/client/**} and {@code /api/back-office/**}
 * wildcards rather than by their own explicit rules.
 *
 * <p>This test fails if either wildcard is removed or narrowed — preventing accidental
 * exposure of unauthenticated upload / download endpoints.
 *
 * <p>It reads SecurityConfig.java as a string rather than booting Spring Security so
 * the test stays fast and doesn't depend on the full application context.
 */
class SecurityConfigCoverageTest {

	private static final Path SECURITY_CONFIG = Path.of(
			"src/main/java/zw/co/innbucks/online/banking/config/SecurityConfig.java");

	@Test
	void clientApiWildcardIsPresent() throws Exception {
		String src = Files.readString(SECURITY_CONFIG);
		assertThat(src)
				.as("Removing /api/client/** would expose /api/client/attachments/** unauthenticated")
				.contains("\"/api/client/**\"");
	}

	@Test
	void backOfficeApiWildcardIsPresent() throws Exception {
		String src = Files.readString(SECURITY_CONFIG);
		assertThat(src)
				.as("Removing /api/back-office/** would expose /api/back-office/attachments/** to non-BO roles")
				.contains("\"/api/back-office/**\"");
	}

	@Test
	void clientWildcardIsGuardedByClientRole() throws Exception {
		String src = Files.readString(SECURITY_CONFIG);
		// Crude but effective — the matcher line for /api/client/** is followed by a hasRole("CLIENT")
		int idx = src.indexOf("\"/api/client/**\"");
		assertThat(idx).isPositive();
		assertThat(src.substring(idx, Math.min(idx + 400, src.length())))
				.contains("hasRole(\"CLIENT\")");
	}

	@Test
	void backOfficeWildcardIsGuardedByBackOfficeRole() throws Exception {
		String src = Files.readString(SECURITY_CONFIG);
		int idx = src.indexOf("\"/api/back-office/**\"");
		assertThat(idx).isPositive();
		// Each BO matcher line is followed by .hasAnyRole("ADMIN", "BACK_OFFICE", ...)
		assertThat(src.substring(idx, Math.min(idx + 400, src.length())))
				.contains("hasAnyRole(\"ADMIN\"");
	}
}
