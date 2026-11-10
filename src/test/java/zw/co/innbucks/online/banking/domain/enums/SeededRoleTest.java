package zw.co.innbucks.online.banking.domain.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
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
	 *
	 * <p>INVOICE_DISCOUNTING_LIMITS_MANAGE — deciding how much a client may borrow. No seeded role
	 * carries it BY REQUEST (2026-08-28): the credit team is still confirming who does this job, and a
	 * seeded role would have pre-empted that decision by handing the capability to whoever already held
	 * the role's name. Granted per person from Admin → Roles instead.
	 * See docs/db/invoice-discounting-limits-role-grant.sql.
	 *
	 * <p>ZIMRA_TAX_PAY_INITIATE / ZIMRA_TAX_PAY_APPROVE — registering the bank's own tax accounts and
	 * paying the bank's own tax. Finance staff do this, and no seeded role is "finance": riding along
	 * with Teller or Operations would let the front counter debit the bank's accounts to ZIMRA. Granted
	 * per person from Admin → Roles, and never both to one person.
	 */
	private static final Set<SystemPermission> DELIBERATELY_ADMIN_ONLY =
			EnumSet.of(SystemPermission.AUDIT_EXPORT, SystemPermission.INVOICE_DISCOUNTING_LIMITS_MANAGE,
					SystemPermission.ZIMRA_TAX_PAY_INITIATE, SystemPermission.ZIMRA_TAX_PAY_APPROVE);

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

	/**
	 * The credit-team separation (UAT round 1, section J: "there is need for specific rights within the
	 * credit team"). Sizing a client's facility and reviewing the invoices drawn against it must be
	 * holdable by different people, and the ONLY thing making that true is that the reviewing roles do
	 * not carry the limits permission. {@code SecurityConfigCoverageTest} pins the URL rule; nothing
	 * pinned the role sets, so widening Credit Officer "just a little" would restore the old state with
	 * a fully green build. Note the permission is deliberately in DELIBERATELY_ADMIN_ONLY — this test is
	 * what stops it drifting back into a seeded role by the side door.
	 */
	@Test
	void invoiceDiscountingLimitsAreHeldApartFromInvoiceReview() {

		assertThat(List.of(SeededRole.CREDIT_OFFICER, SeededRole.CREDIT_SUPERVISOR))
				.as("neither reviewing role may hold the limits permission — that separation IS the "
						+ "feature, and granting it back here would silently undo it")
				.allSatisfy(role -> assertThat(role.getPermissions())
						.doesNotContain(SystemPermission.INVOICE_DISCOUNTING_LIMITS_MANAGE));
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
