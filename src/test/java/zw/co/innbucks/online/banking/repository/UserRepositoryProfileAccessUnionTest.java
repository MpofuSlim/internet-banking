package zw.co.innbucks.online.banking.repository;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.test.context.ActiveProfiles;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.domain.model.UserProfileAccess;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Approver discovery across profile links — the silent-failure guard for multi-profile access.
 *
 * Every approval notification in the app funnels through these two queries. If a linked approver is missing
 * from them, the feature still *looks* like it works: the user can switch in and approve, they are simply
 * never told there is anything to approve, and the subsidiary's payments quietly sit. Nothing surfaces that
 * as an error, which is exactly why it is pinned down here.
 */
@DataJpaTest
@ActiveProfiles("test")
class UserRepositoryProfileLinkUnionTest {

	private static final String HOME       = "participant-home";
	private static final String SUBSIDIARY = "participant-subsidiary";

	private static final SystemPermission APPROVE = SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION;
	private static final SystemPermission BALANCE = SystemPermission.ROLE_CLIENT_ACCOUNT_BALANCE;

	@Autowired private TestEntityManager em;
	@Autowired private UserRepository    repository;

	private Permission permission(SystemPermission name) {

		return em.persistFlushFind(Permission.builder().name(name).description(name.name()).build());
	}

	private User saveUser(String email, String participantId, Set<Permission> permissions) {

		return em.persistFlushFind(User.builder()
				.firstName("Test").lastName("User").email(email)
				.active(true).participantId(participantId)
				.permissions(permissions)
				.build());
	}

	private UserProfileAccess saveLink(User user, String participantId, boolean active,
	                                     Set<Permission> permissions) {

		return em.persistFlushFind(UserProfileAccess.builder()
				.userId(user.getId()).participantId(participantId)
				.active(active).permissions(permissions)
				.build());
	}

	@Test
	@DisplayName("a user whose HOME is the profile is found, exactly as before links existed")
	void nativeUserIsFound() {

		var approve = permission(APPROVE);
		var native_ = saveUser("native@example.com", SUBSIDIARY, Set.of(approve));
		em.clear();

		assertThat(repository.findUsersByParticipantIdAndPermission(SUBSIDIARY, APPROVE))
				.extracting(User::getId)
				.containsExactly(native_.getId());
	}

	@Test
	@DisplayName("a LINKED approver at another profile is found — the whole point of the union")
	void linkedUserIsFound() {

		var approve = permission(APPROVE);
		var linked = saveUser("linked@example.com", HOME, Set.of(approve));
		saveLink(linked, SUBSIDIARY, true, Set.of(approve));
		em.clear();

		assertThat(repository.findUsersByParticipantIdAndPermission(SUBSIDIARY, APPROVE))
				.extracting(User::getId)
				.containsExactly(linked.getId());
	}

	@Test
	@DisplayName("a SUSPENDED link does not notify — suspended access is not access")
	void suspendedLinkIsNotFound() {

		var approve = permission(APPROVE);
		var linked = saveUser("suspended@example.com", HOME, Set.of(approve));
		saveLink(linked, SUBSIDIARY, false, Set.of(approve));
		em.clear();

		assertThat(repository.findUsersByParticipantIdAndPermission(SUBSIDIARY, APPROVE)).isEmpty();
	}

	@Test
	@DisplayName("a SOFT-DELETED link does not notify")
	void softDeletedLinkIsNotFound() {

		var approve = permission(APPROVE);
		var linked = saveUser("removed@example.com", HOME, Set.of(approve));
		var link = saveLink(linked, SUBSIDIARY, true, Set.of(approve));

		link.setDeleted(LocalDateTime.now());
		em.persistAndFlush(link);
		em.clear();

		assertThat(repository.findUsersByParticipantIdAndPermission(SUBSIDIARY, APPROVE)).isEmpty();
	}

	// The mandate is per-profile. Someone who may only LOOK at the subsidiary must never be asked to approve
	// there, even when they are a full signatory at home — that is the asymmetric-mandate promise.
	@Test
	@DisplayName("a VIEW-ONLY link is not notified to approve, even for an approver at home")
	void linkWithoutThePermissionIsNotFound() {

		var approve = permission(APPROVE);
		var balance = permission(BALANCE);

		var linked = saveUser("viewonly@example.com", HOME, Set.of(approve));
		saveLink(linked, SUBSIDIARY, true, Set.of(balance));
		em.clear();

		assertThat(repository.findUsersByParticipantIdAndPermission(SUBSIDIARY, APPROVE)).isEmpty();
	}

	@Test
	@DisplayName("native and linked approvers are returned together, each exactly once")
	void nativeAndLinkedAreUnionedWithoutDuplicates() {

		var approve = permission(APPROVE);

		var native_ = saveUser("native@example.com", SUBSIDIARY, Set.of(approve));
		var linked = saveUser("linked@example.com", HOME, Set.of(approve));
		saveLink(linked, SUBSIDIARY, true, Set.of(approve));

		// Noise that must NOT appear: an approver at an unrelated profile with no link here.
		saveUser("elsewhere@example.com", HOME, Set.of(approve));
		em.clear();

		assertThat(repository.findUsersByParticipantIdAndPermission(SUBSIDIARY, APPROVE))
				.extracting(User::getId)
				.containsExactlyInAnyOrder(native_.getId(), linked.getId());
	}

	// Departments are a back-office construct; a linked client user carries no groupId and so falls into the
	// "no department" arm. Correct: no department can exclude someone who is in none.
	@Test
	@DisplayName("the department-scoped variant also finds a linked approver (links carry no department)")
	void groupScopedVariantFindsLinkedUser() {

		var approve = permission(APPROVE);
		var linked = saveUser("linked@example.com", HOME, Set.of(approve));
		saveLink(linked, SUBSIDIARY, true, Set.of(approve));
		em.clear();

		assertThat(repository.findUsersByParticipantIdAndPermissionAndGroupId(SUBSIDIARY, APPROVE, "group-1"))
				.extracting(User::getId)
				.containsExactly(linked.getId());
	}

	@Test
	@DisplayName("the department-scoped variant still excludes a suspended link")
	void groupScopedVariantExcludesSuspendedLink() {

		var approve = permission(APPROVE);
		var linked = saveUser("suspended@example.com", HOME, Set.of(approve));
		saveLink(linked, SUBSIDIARY, false, Set.of(approve));
		em.clear();

		assertThat(repository.findUsersByParticipantIdAndPermissionAndGroupId(SUBSIDIARY, APPROVE, "group-1"))
				.isEmpty();
	}

	@Test
	@DisplayName("a link to a DIFFERENT profile does not leak into this profile's approvers")
	void linkToAnotherProfileIsNotFound() {

		var approve = permission(APPROVE);
		var linked = saveUser("other@example.com", HOME, Set.of(approve));
		saveLink(linked, "participant-unrelated", true, Set.of(approve));
		em.clear();

		assertThat(repository.findUsersByParticipantIdAndPermission(SUBSIDIARY, APPROVE)).isEmpty();
	}
}
