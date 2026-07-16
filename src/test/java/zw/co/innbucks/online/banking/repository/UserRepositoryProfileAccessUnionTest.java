package zw.co.innbucks.online.banking.repository;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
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
class UserRepositoryProfileAccessUnionTest {

	private static final String HOME       = "participant-home";
	private static final String SUBSIDIARY = "participant-subsidiary";

	private static final SystemPermission APPROVE = SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION;
	private static final SystemPermission BALANCE = SystemPermission.ROLE_CLIENT_ACCOUNT_BALANCE;

	private static final Pageable PAGE = PageRequest.of(0, 20);

	@Autowired private TestEntityManager em;
	@Autowired private UserRepository    repository;

	private Permission permission(SystemPermission name) {

		return em.persistFlushFind(Permission.builder().name(name).description(name.name()).build());
	}

	private User saveUser(String email, String participantId, Set<Permission> permissions) {

		return saveUser("Test", email, participantId, permissions, true);
	}

	private User saveUser(String firstName, String email, String participantId, Set<Permission> permissions,
	                      boolean active) {

		return em.persistFlushFind(User.builder()
				.firstName(firstName).lastName("User").email(email)
				.active(active).participantId(participantId)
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

	// ---- "who can act at this profile": findProfileMembers / searchProfileMembers / countProfileMembers /
	//      findProfileMember — the same union, asked as a membership list rather than a notification list.
	//
	// This list feeds the approval-tier member picker. A linked approver who cannot be SEEN here cannot be
	// made a tier member — and at a TIERED client tier membership is what makes an approval eligible. So
	// approver discovery (the queries above) would go on notifying them while the eligibility check refused
	// their vote. Notified-then-refused is worse than never notified: the work looks staffed and is not.

	private List<String> memberIds() {

		return repository.findProfileMembers(SUBSIDIARY, PAGE).getContent().stream().map(User::getId).toList();
	}

	private List<String> searchIds(String search) {

		return repository.searchProfileMembers(SUBSIDIARY, search, PAGE).getContent().stream()
				.map(User::getId).toList();
	}

	/** Every member-facing query, asked at once — they must agree, or the picker and the count disagree. */
	private void assertIsMemberOfSubsidiary(User user, boolean expected) {

		if (expected) {
			assertThat(memberIds()).containsExactly(user.getId());
			assertThat(searchIds(user.getEmail())).containsExactly(user.getId());
			assertThat(repository.findProfileMember(SUBSIDIARY, user.getId())).isPresent();
			assertThat(repository.countProfileMembers(SUBSIDIARY)).isEqualTo(1L);
		} else {
			assertThat(memberIds()).isEmpty();
			assertThat(searchIds(user.getEmail())).isEmpty();
			assertThat(repository.findProfileMember(SUBSIDIARY, user.getId())).isEmpty();
			assertThat(repository.countProfileMembers(SUBSIDIARY)).isZero();
		}
	}

	@Test
	@DisplayName("member queries: a NATIVE user of the profile is a member")
	void nativeUserIsAProfileMember() {

		var native_ = saveUser("native@example.com", SUBSIDIARY, Set.of(permission(APPROVE)));
		em.clear();

		assertIsMemberOfSubsidiary(native_, true);
	}

	@Test
	@DisplayName("member queries: a user holding ACTIVE profile access is a member — the whole point")
	void activeAccessHolderIsAProfileMember() {

		var approve = permission(APPROVE);
		var linked = saveUser("linked@example.com", HOME, Set.of(approve));   // home is a DIFFERENT profile
		saveLink(linked, SUBSIDIARY, true, Set.of(approve));
		em.clear();

		assertIsMemberOfSubsidiary(linked, true);
	}

	@Test
	@DisplayName("member queries: SUSPENDED access is not membership")
	void suspendedAccessHolderIsNotAProfileMember() {

		var approve = permission(APPROVE);
		var linked = saveUser("suspended@example.com", HOME, Set.of(approve));
		saveLink(linked, SUBSIDIARY, false, Set.of(approve));
		em.clear();

		assertIsMemberOfSubsidiary(linked, false);
	}

	@Test
	@DisplayName("member queries: SOFT-DELETED access is not membership")
	void revokedAccessHolderIsNotAProfileMember() {

		var approve = permission(APPROVE);
		var linked = saveUser("revoked@example.com", HOME, Set.of(approve));
		var link = saveLink(linked, SUBSIDIARY, true, Set.of(approve));

		link.setDeleted(LocalDateTime.now());
		em.persistAndFlush(link);
		em.clear();

		assertIsMemberOfSubsidiary(linked, false);
	}

	@Test
	@DisplayName("member queries: access to a DIFFERENT profile is not membership of this one")
	void accessToAnotherProfileIsNotAProfileMember() {

		var approve = permission(APPROVE);
		var linked = saveUser("elsewhere@example.com", HOME, Set.of(approve));
		saveLink(linked, "participant-unrelated", true, Set.of(approve));
		em.clear();

		assertIsMemberOfSubsidiary(linked, false);
	}

	// SELECT DISTINCT: a user who is both native AND linked must appear once. Twice would double-count the
	// membership total and offer the same person twice in the tier picker.
	@Test
	@DisplayName("member queries: a user who is both native and linked appears exactly once")
	void nativeAndLinkedUserIsNotDuplicated() {

		var approve = permission(APPROVE);
		var both = saveUser("both@example.com", SUBSIDIARY, Set.of(approve));
		saveLink(both, SUBSIDIARY, true, Set.of(approve));
		em.clear();

		assertThat(repository.findProfileMembers(SUBSIDIARY, PAGE).getContent())
				.extracting(User::getId)
				.containsExactly(both.getId());
		assertThat(repository.searchProfileMembers(SUBSIDIARY, "both@example.com", PAGE).getContent())
				.extracting(User::getId)
				.containsExactly(both.getId());
		assertThat(repository.countProfileMembers(SUBSIDIARY)).isEqualTo(1L);
	}

	// findProfileMember is the eligibility lookup behind tier membership, so it adds the one filter the list
	// queries do not: a deactivated user cannot act anywhere, native or linked.
	@Test
	@DisplayName("findProfileMember: a DEACTIVATED user cannot act at the profile, native or linked")
	void deactivatedUserIsNotAnActingMember() {

		var approve = permission(APPROVE);

		var nativeInactive = saveUser("Ndhlovu", "native.off@example.com", SUBSIDIARY, Set.of(approve), false);

		var linkedInactive = saveUser("Banda", "linked.off@example.com", HOME, Set.of(approve), false);
		saveLink(linkedInactive, SUBSIDIARY, true, Set.of(approve));
		em.clear();

		assertThat(repository.findProfileMember(SUBSIDIARY, nativeInactive.getId())).isEmpty();
		assertThat(repository.findProfileMember(SUBSIDIARY, linkedInactive.getId())).isEmpty();
	}

	@Test
	@DisplayName("searchProfileMembers: matches on first name or email, and still honours the union")
	void searchMatchesNameOrEmailAcrossTheUnion() {

		var approve = permission(APPROVE);

		var native_ = saveUser("Tendai", "tendai@example.com", SUBSIDIARY, Set.of(approve), true);
		var linked = saveUser("Tendai", "tendai.linked@example.com", HOME, Set.of(approve), true);
		saveLink(linked, SUBSIDIARY, true, Set.of(approve));

		// Same first name, but no access here: the search must not become a back door into every user.
		saveUser("Tendai", "tendai.stranger@example.com", HOME, Set.of(approve), true);
		em.clear();

		// First name, case-insensitively — matches the native AND the linked member, nobody else.
		assertThat(repository.searchProfileMembers(SUBSIDIARY, "tend", PAGE).getContent())
				.extracting(User::getId)
				.containsExactlyInAnyOrder(native_.getId(), linked.getId());

		// Email, narrowing to the linked member alone.
		assertThat(repository.searchProfileMembers(SUBSIDIARY, "tendai.linked@", PAGE).getContent())
				.extracting(User::getId)
				.containsExactly(linked.getId());

		// The stranger's own email finds nothing here — they are not a member of this profile.
		assertThat(repository.searchProfileMembers(SUBSIDIARY, "tendai.stranger@", PAGE).getContent()).isEmpty();
	}
}
