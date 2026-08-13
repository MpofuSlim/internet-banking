package zw.co.innbucks.online.banking.support;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;

import java.util.Arrays;

/**
 * Helper for injecting / clearing an {@link AuthenticatedUser} in the
 * security context during unit tests. Prefer
 * {@link MockSecurityContextExtension} for automatic setup/teardown;
 * these methods are for tests that need custom authorities mid-test.
 */
public final class MockSecurityContext {

	private MockSecurityContext() {
	}

	public static AuthenticatedUser setCurrentUser(AuthenticatedUser user) {
		UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
				user, "n/a", user.getAuthorities());
		SecurityContextHolder.getContext().setAuthentication(auth);
		return user;
	}

	public static AuthenticatedUser setDefaultUser() {
		return setCurrentUser(TestFixtures.authenticatedUser());
	}

	/**
	 * Replaces the current user with one holding exactly the given permissions.
	 * Keeps the default id/name/email/msisdn/participantId from
	 * {@link TestFixtures#authenticatedUser()} so WebUtil.getXxx() calls still work.
	 */
	public static AuthenticatedUser setUserWithPermissions(SystemPermission... permissions) {
		AuthenticatedUser user = TestFixtures.authenticatedUser();
		user.setAuthorities(Arrays.stream(permissions)
				.map(p -> new SimpleGrantedAuthority(p.name()))
				.toList());
		return setCurrentUser(user);
	}

	/** Same as {@link #setUserWithPermissions(SystemPermission...)} but also overrides the user id. */
	public static AuthenticatedUser setUserWithIdAndPermissions(String userId, SystemPermission... permissions) {
		AuthenticatedUser user = setUserWithPermissions(permissions);
		user.setId(userId);
		return user;
	}

	/**
	 * Same again, plus the user's department. Pass a null groupId for "no department" — the case
	 * department segregation deliberately never refuses, so it is the one most worth testing.
	 */
	public static AuthenticatedUser setUserWithIdPermissionsAndGroup(String userId, String groupId,
	                                                                 SystemPermission... permissions) {
		AuthenticatedUser user = setUserWithIdAndPermissions(userId, permissions);
		user.setGroupId(groupId);
		return user;
	}

	public static void clear() {
		SecurityContextHolder.clearContext();
	}
}
