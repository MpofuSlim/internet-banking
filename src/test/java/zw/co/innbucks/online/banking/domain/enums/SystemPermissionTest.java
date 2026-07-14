package zw.co.innbucks.online.banking.domain.enums;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Invariants the permission catalog and seeded roles must hold. A failure here
 * means a new value was added without deciding its scope/domain or without
 * keeping the seeded-role definitions coherent — fix the value, not the test.
 */
class SystemPermissionTest {

	@Test
	void backOfficePermissionsAlwaysCarryADomain() {

		SystemPermission.backOfficePermissions()
				.forEach(p -> assertThat(p.getDomain())
						.as("BACK_OFFICE permission %s must declare a domain for the role matrix", p)
						.isNotBlank());
	}

	@Test
	void backOfficePermissionNamesUseTheBusinessActionVerbSet() {

		// _EXPORT joined the set for the audit trail. Neither existing verb fits: audit records are
		// immutable so nothing is "managed", and taking a COPY of them out of the system is a distinct
		// capability from reading them on screen — worth its own permission, not a euphemism.
		List<String> verbs = List.of("_VIEW", "_INITIATE", "_APPROVE", "_MANAGE", "_PROCESS", "_EXPORT");

		SystemPermission.backOfficePermissions()
				.forEach(p -> assertThat(verbs.stream().anyMatch(v -> p.name().endsWith(v)))
						.as("%s must end with one of the business action verbs %s", p, verbs)
						.isTrue());
	}

	@Test
	void backOfficePermissionsNeverUseTheLegacyRolePrefix() {

		SystemPermission.backOfficePermissions()
				.forEach(p -> assertThat(p.name())
						.as("granular permissions are bare business names, not ROLE_* bundles")
						.doesNotStartWith("ROLE_"));
	}

	@Test
	void nonBackOfficeScopesNeverCarryADomain() {

		Arrays.stream(SystemPermission.values())
				.filter(p -> PermissionScope.BACK_OFFICE != p.getScope())
				.forEach(p -> assertThat(p.getDomain())
						.as("%s is not in the role matrix and must not declare a domain", p)
						.isNull());
	}

	@Test
	void everyDomainSplitsReadFromAct() {

		var domains = SystemPermission.backOfficePermissions().stream()
				.map(SystemPermission::getDomain)
				.distinct()
				.toList();

		domains.forEach(domain -> {
			boolean hasView = SystemPermission.backOfficePermissions().stream()
					.anyMatch(p -> domain.equals(p.getDomain()) && p.name().endsWith("_VIEW"));
			assertThat(hasView)
					.as("domain '%s' needs a _VIEW permission so read-only roles can include it", domain)
					.isTrue();
		});
	}

	@Test
	void seededRolesOnlyBundleBackOfficePermissions() {

		Arrays.stream(SeededRole.values())
				.forEach(role -> role.getPermissions()
						.forEach(p -> assertThat(p.getScope())
								.as("seeded role %s contains %s which is not BACK_OFFICE scoped", role, p)
								.isEqualTo(PermissionScope.BACK_OFFICE)));
	}

	@Test
	void supervisorsContainTheirOfficerCounterpartsPermissions() {

		assertThat(SeededRole.TELLER_SUPERVISOR.getPermissions())
				.containsAll(SeededRole.TELLER.getPermissions());
		assertThat(SeededRole.OPERATIONS_SUPERVISOR.getPermissions())
				.containsAll(SeededRole.OPERATIONS_OFFICER.getPermissions());
		assertThat(SeededRole.SYSTEM_SUPPORT_SUPERVISOR.getPermissions())
				.containsAll(SeededRole.SYSTEM_SUPPORT.getPermissions());
	}

	@Test
	void auditorHoldsExactlyTheViewPermissions() {

		// Exactly the views — and deliberately NOT AUDIT_EXPORT. Reading the trail on screen and taking a
		// copy of it out of the bank are different acts; export is granted per person from Admin → Roles.
		// See docs/db/audit-trail.sql.
		var allViews = SystemPermission.backOfficePermissions().stream()
				.filter(p -> p.name().endsWith("_VIEW"))
				.toList();

		assertThat(SeededRole.AUDITOR.getPermissions())
				.containsExactlyInAnyOrderElementsOf(allViews);
	}

	@Test
	void legacyBundlesMapToAtMostOneSeededRole() {

		var legacySources = Arrays.stream(SeededRole.values())
				.map(SeededRole::getLegacyBundle)
				.filter(java.util.Objects::nonNull)
				.toList();

		assertThat(legacySources).doesNotHaveDuplicates();
		legacySources.forEach(legacy -> assertThat(legacy.getScope())
				.as("legacy bundle %s must be LEGACY scoped", legacy)
				.isEqualTo(PermissionScope.LEGACY));
	}
}
