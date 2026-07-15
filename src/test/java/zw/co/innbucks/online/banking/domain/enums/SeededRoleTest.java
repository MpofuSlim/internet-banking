package zw.co.innbucks.online.banking.domain.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The permission catalog has two halves, and passing one says nothing about the other:
 * {@code BackOfficePermissionUsageTest} proves every permission is ENFORCED somewhere; this proves every
 * permission is GRANTABLE to somebody. A permission that is enforced but that no seeded role carries is
 * reachable only by ROLE_ADMIN — so the screen it guards is, in practice, shut to the people who need it.
 */
@DisplayName("SeededRole")
class SeededRoleTest {

	/**
	 * Permissions no seeded role carries ON PURPOSE. Each one here is a decision, not an oversight, and
	 * must stay justified — an entry added to silence this test is an entry that will quietly close a
	 * screen to everyone but the admin.
	 *
	 * <p>AUDIT_EXPORT — reading the trail on screen and taking a COPY of it out of the bank are different
	 * acts. Export is granted per person from Admin → Roles rather than riding along with a role.
	 * See docs/db/audit-trail.sql.
	 */
	private static final Set<SystemPermission> DELIBERATELY_ADMIN_ONLY = EnumSet.of(SystemPermission.AUDIT_EXPORT);

	@Test
	void everyBackOfficePermissionIsGrantableBySomeSeededRole() {

		Set<SystemPermission> granted = Arrays.stream(SeededRole.values())
				.flatMap(role -> role.getPermissions().stream())
				.collect(Collectors.toCollection(() -> EnumSet.noneOf(SystemPermission.class)));

		assertThat(SystemPermission.backOfficePermissions())
				.filteredOn(permission -> !DELIBERATELY_ADMIN_ONLY.contains(permission))
				.as("permission is enforced but NO seeded role grants it — only ROLE_ADMIN could hold it, so "
						+ "the screen it guards is shut to the people who need it. Add it to the role that "
						+ "needs it, or, if withholding it is deliberate, add it to DELIBERATELY_ADMIN_ONLY "
						+ "with the reason")
				.allSatisfy(permission -> assertThat(granted).contains(permission));
	}

	@Test
	void deliberatelyAdminOnlyPermissionsAreStillNotGrantedByAnyRole() {

		// The other direction: if someone later grants one of these to a seeded role, that is a real policy
		// change and should be a conscious edit here, not a silent widening of who can take the audit trail
		// out of the bank.
		Set<SystemPermission> granted = Arrays.stream(SeededRole.values())
				.flatMap(role -> role.getPermissions().stream())
				.collect(Collectors.toCollection(() -> EnumSet.noneOf(SystemPermission.class)));

		assertThat(DELIBERATELY_ADMIN_ONLY)
				.as("this permission is withheld from every seeded role on purpose — granting it is a policy "
						+ "decision, so make it here, deliberately")
				.allSatisfy(permission -> assertThat(granted).doesNotContain(permission));
	}
}
