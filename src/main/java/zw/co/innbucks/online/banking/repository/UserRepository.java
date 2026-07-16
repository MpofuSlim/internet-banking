package zw.co.innbucks.online.banking.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.User;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserRepository extends JpaCrudRepository<User> {

	User findFirstByCredential_Username(String username);

	User findFirstByEmail(String email);

	// NATIVE members only — the users whose own record names this participant. Keep it that way: duplicate
	// detection asks "who is already a user AT the target profile", and a profile-access holder is precisely
	// the person we are linking, not a duplicate of them.
	List<User> findAllByParticipantId(String participantId);

	Page<User> findAllByParticipantId(String participantId, Pageable pageable);

	// ---- "who can act at this profile" — native members ∪ active profile-access holders ----
	//
	// This is the truthful answer to the back office question "who can act here?", and it is NOT optional
	// dressing. The approval-tier member picker is fed by this list: a linked approver who cannot be SEEN
	// here cannot be added to a tier, and at a TIERED participant tier membership is what makes an approval
	// eligible. They would be notified (approver discovery unions them) and then refused. Notified-then-
	// refused is worse than never notified.
	//
	// Deliberately separate methods rather than widening findAllByParticipantId: that one still has callers
	// (duplicate detection) that genuinely want native-only.
	@Query("SELECT DISTINCT u FROM User u WHERE u.participantId = :participantId " +
			"OR EXISTS (SELECT 1 FROM UserProfileAccess a WHERE a.userId = u.id " +
			"           AND a.participantId = :participantId AND a.active = true AND a.deleted IS NULL)")
	Page<User> findProfileMembers(@Param("participantId") String participantId, Pageable pageable);

	@Query("SELECT DISTINCT u FROM User u WHERE (u.participantId = :participantId " +
			"OR EXISTS (SELECT 1 FROM UserProfileAccess a WHERE a.userId = u.id " +
			"           AND a.participantId = :participantId AND a.active = true AND a.deleted IS NULL)) " +
			"AND (LOWER(u.firstName) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(u.lastName) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(u.email) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(u.msisdn) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\')")
	Page<User> searchProfileMembers(@Param("participantId") String participantId,
	                                @Param("search") String search,
	                                Pageable pageable);

	@Query("SELECT count(DISTINCT u) FROM User u WHERE u.participantId = :participantId " +
			"OR EXISTS (SELECT 1 FROM UserProfileAccess a WHERE a.userId = u.id " +
			"           AND a.participantId = :participantId AND a.active = true AND a.deleted IS NULL)")
	long countProfileMembers(@Param("participantId") String participantId);

	/**
	 * One user, IF they can act at this profile — natively or through active profile access.
	 * The lookup approval-tier membership is resolved through: a tier member is "someone who may approve
	 * here", and that set is now a superset of the participant's own users.
	 */
	@Query("SELECT u FROM User u WHERE u.id = :userId AND u.active = true AND (u.participantId = :participantId " +
			"OR EXISTS (SELECT 1 FROM UserProfileAccess a WHERE a.userId = u.id " +
			"           AND a.participantId = :participantId AND a.active = true AND a.deleted IS NULL))")
	Optional<User> findProfileMember(@Param("participantId") String participantId,
	                                 @Param("userId") String userId);

	// Everyone who can exercise :permission AT :participantId — the query behind every approval
	// notification, so a user missing from it is a user who never learns there is anything to approve.
	//
	// Two ways to belong to a profile, and BOTH must be here:
	//   1. it is their default profile    -> u.participantId, mandate on the user row (direct permissions for
	//                                     client users, via roles for back office users)
	//   2. they hold a profile link    -> an ACTIVE, live row in user_profile_access, mandate on the LINK
	//
	// Miss the second and multi-profile access fails silently in the worst possible way: a linked approver
	// can see and approve the subsidiary's work but is never told it exists, so payments simply sit.
	// The link's own permissions are matched — a view-only link must NOT be notified to approve.
	// DISTINCT keeps a user who is both native AND linked (impossible today, but cheap to defend) to one row.
	@Query("SELECT DISTINCT u FROM User u " +
			"LEFT JOIN u.permissions p LEFT JOIN u.roles r LEFT JOIN r.permissions rp " +
			"WHERE (u.participantId = :participantId AND (p.name = :permission OR rp.name = :permission)) " +
			"OR EXISTS (SELECT 1 FROM UserProfileAccess l JOIN l.permissions lp " +
			"           WHERE l.userId = u.id AND l.participantId = :participantId " +
			"           AND l.active = true AND l.deleted IS NULL AND lp.name = :permission)")
	List<User> findUsersByParticipantIdAndPermission(@Param("participantId") String participantId,
	                                                 @Param("permission") SystemPermission permission);

	// Department-scoped variant for back office approval notifications: only approvers in the
	// initiator's department, plus department-less cross-department staff (admin, system support)
	// who can approve across all departments. The "OR groupId IS NULL" mirrors the break-glass in
	// AuthorizationServiceImpl.validateDepartmentSegregation, keeping who-gets-notified aligned with
	// who-can-actually-approve.
	//
	// Linked users carry no groupId (departments are a back office construct and a link is a client
	// mandate), so they fall into the "groupId IS NULL" arm and are notified regardless of department —
	// which is correct: they are not members of any department, so no department can exclude them.
	@Query("SELECT DISTINCT u FROM User u " +
			"LEFT JOIN u.permissions p LEFT JOIN u.roles r LEFT JOIN r.permissions rp " +
			"WHERE ((u.participantId = :participantId AND (p.name = :permission OR rp.name = :permission)) " +
			"OR EXISTS (SELECT 1 FROM UserProfileAccess l JOIN l.permissions lp " +
			"           WHERE l.userId = u.id AND l.participantId = :participantId " +
			"           AND l.active = true AND l.deleted IS NULL AND lp.name = :permission)) " +
			"AND (u.groupId = :groupId OR u.groupId IS NULL)")
	List<User> findUsersByParticipantIdAndPermissionAndGroupId(@Param("participantId") String participantId,
	                                                           @Param("permission") SystemPermission permission,
	                                                           @Param("groupId") String groupId);

	@Query("SELECT u FROM User u WHERE u.participantId = :participantId AND (" +
			"LOWER(u.firstName) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(u.lastName) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(u.email) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(u.msisdn) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\')")
	Page<User> searchClientUsers(@Param("participantId") String participantId,
	                             @Param("search") String search,
	                             Pageable pageable);

	long countAllByParticipantId(String participantId);

	long countAllByRoles_Id(String roleId);

	long countAllByGroupId(String groupId);

	@Query("SELECT r.id, count(u) FROM User u JOIN u.roles r GROUP BY r.id")
	List<Object[]> countUsersGroupedByRole();

	@Query("SELECT u.groupId, count(u) FROM User u WHERE u.groupId IS NOT NULL GROUP BY u.groupId")
	List<Object[]> countUsersGroupedByGroup();

	List<User> findDistinctByPermissions_NameIn(List<SystemPermission> permissionNames);

	Optional<User> findFirstByParticipantIdAndId(String participant, String userId);

}
