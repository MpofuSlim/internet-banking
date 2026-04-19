package zw.co.innbucks.online.banking.support;

import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * JUnit 5 extension that installs the default {@link TestFixtures#authenticatedUser()}
 * before each test and clears the security context afterwards.
 *
 * Usage: {@code @ExtendWith({MockitoExtension.class, MockSecurityContextExtension.class})}.
 * Individual tests can still call {@link MockSecurityContext#setUserWithPermissions} mid-test
 * to override the default user.
 */
public class MockSecurityContextExtension implements BeforeEachCallback, AfterEachCallback {

	@Override
	public void beforeEach(ExtensionContext context) {
		MockSecurityContext.setDefaultUser();
	}

	@Override
	public void afterEach(ExtensionContext context) {
		MockSecurityContext.clear();
	}
}
