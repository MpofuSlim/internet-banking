package zw.co.innbucks.online.banking.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.test.context.ActiveProfiles;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.domain.model.Role;
import zw.co.innbucks.online.banking.domain.model.User;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercises the role tables and the user_roles traversal against H2 — the
 * mapping (join tables, soft delete, the role-or-direct permission query)
 * only proves itself at the SQL level.
 */
@DataJpaTest
@ActiveProfiles("test")
class RoleRepositoryTest {

	private static final String PID = "participant-1";

	@Autowired private TestEntityManager em;
	@Autowired private RoleRepository roleRepository;
	@Autowired private UserRepository userRepository;

	private Permission savePermission(SystemPermission name) {
		return em.persistFlushFind(Permission.builder()
				.name(name).description(name.getDescription()).build());
	}

	private Role saveRole(String name, Permission... permissions) {
		return em.persistFlushFind(Role.builder()
				.name(name).description("d").systemRole(false)
				.permissions(Set.of(permissions)).build());
	}

	private User saveUser(String email, Set<Role> roles, Set<Permission> permissions) {
		return saveUser(email, null, roles, permissions);
	}

	private User saveUser(String email, String groupId, Set<Role> roles, Set<Permission> permissions) {
		return em.persistFlushFind(User.builder()
				.firstName("Test").lastName("User").email(email)
				.active(true).participantId(PID).groupId(groupId)
				.roles(roles).permissions(permissions).build());
	}

	@Test
	void existsByNameIgnoresSoftDeletedRoles() {
		Role role = saveRole("Payments Clerk", savePermission(SystemPermission.BATCH_VIEW));

		assertThat(roleRepository.existsByName("Payments Clerk")).isTrue();

		role.setDeleted(LocalDateTime.now());
		em.persistAndFlush(role);
		em.clear();

		assertThat(roleRepository.existsByName("Payments Clerk")).isFalse();
	}

	@Test
	void countAllByRolesIdTraversesTheJoinTable() {
		Permission view = savePermission(SystemPermission.BATCH_VIEW);
		Role clerk = saveRole("Clerk", view);
		Role auditor = saveRole("Auditor Copy", view);

		saveUser("a@x.zw", Set.of(clerk), Set.of());
		saveUser("b@x.zw", Set.of(clerk, auditor), Set.of());
		saveUser("c@x.zw", Set.of(), Set.of());

		assertThat(userRepository.countAllByRoles_Id(clerk.getId())).isEqualTo(2);
		assertThat(userRepository.countAllByRoles_Id(auditor.getId())).isEqualTo(1);
	}

	@Test
	void groupedUserCountMatchesPerRoleCounts() {
		Permission view = savePermission(SystemPermission.BATCH_VIEW);
		Role clerk = saveRole("Clerk", view);
		Role unheld = saveRole("Unheld", view);
		saveUser("a@x.zw", Set.of(clerk), Set.of());
		saveUser("b@x.zw", Set.of(clerk), Set.of());

		var counts = userRepository.countUsersGroupedByRole();

		assertThat(counts).anySatisfy(row -> {
			assertThat(row[0]).isEqualTo(clerk.getId());
			assertThat(row[1]).isEqualTo(2L);
		});
		assertThat(counts).noneMatch(row -> row[0].equals(unheld.getId()));
	}

	@Test
	void participantPermissionQueryMatchesDirectAndRoleGrantedAlike() {
		Permission approve = savePermission(SystemPermission.TRANSFER_APPROVE);
		Role supervisor = saveRole("Supervisor", approve);

		User viaRole = saveUser("role@x.zw", Set.of(supervisor), Set.of());
		User direct = saveUser("direct@x.zw", Set.of(), Set.of(approve));
		saveUser("neither@x.zw", Set.of(), Set.of());

		List<User> holders = userRepository.findUsersByParticipantIdAndPermission(
				PID, SystemPermission.TRANSFER_APPROVE);

		assertThat(holders).extracting(User::getId)
				.containsExactlyInAnyOrder(viaRole.getId(), direct.getId());
	}

	@Test
	void departmentScopedApproverQueryKeepsOwnDepartmentAndDepartmentlessStaff() {
		Permission approve = savePermission(SystemPermission.TRANSFER_APPROVE);

		User sameTeam = saveUser("same@x.zw", "team-a", Set.of(), Set.of(approve));
		User crossDept = saveUser("admin@x.zw", null, Set.of(), Set.of(approve));   // break-glass: approves anywhere
		saveUser("other@x.zw", "team-b", Set.of(), Set.of(approve));                // different department — excluded
		saveUser("noperm@x.zw", "team-a", Set.of(), Set.of());                      // same department, no permission

		List<User> recipients = userRepository.findUsersByParticipantIdAndPermissionAndGroupId(
				PID, SystemPermission.TRANSFER_APPROVE, "team-a");

		assertThat(recipients).extracting(User::getId)
				.containsExactlyInAnyOrder(sameTeam.getId(), crossDept.getId());
	}

	@Test
	void legacyCandidateQueryFindsOnlyHoldersOfTheGivenNames() {
		Permission legacy = savePermission(SystemPermission.ROLE_BACK_OFFICE_TELLER);
		Permission modern = savePermission(SystemPermission.BATCH_VIEW);

		User legacyHolder = saveUser("legacy@x.zw", Set.of(), Set.of(legacy));
		saveUser("modern@x.zw", Set.of(), Set.of(modern));

		List<User> candidates = userRepository.findDistinctByPermissions_NameIn(
				List.of(SystemPermission.ROLE_BACK_OFFICE_TELLER, SystemPermission.ROLE_BACK_OFFICE));

		assertThat(candidates).extracting(User::getId).containsExactly(legacyHolder.getId());
	}
}
