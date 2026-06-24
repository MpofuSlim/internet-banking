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

	List<User> findAllByParticipantId(String participantId);

	Page<User> findAllByParticipantId(String participantId, Pageable pageable);

	// Matches the permission whether held directly (client model) or through an
	// assigned role (back office model) — callers don't care which.
	@Query("SELECT DISTINCT u FROM User u " +
			"LEFT JOIN u.permissions p LEFT JOIN u.roles r LEFT JOIN r.permissions rp " +
			"WHERE u.participantId = :participantId AND (p.name = :permission OR rp.name = :permission)")
	List<User> findUsersByParticipantIdAndPermission(@Param("participantId") String participantId,
	                                                 @Param("permission") SystemPermission permission);

	// Department-scoped variant for back office approval notifications: only approvers in the
	// initiator's department, plus department-less cross-department staff (admin, system support)
	// who can approve across all departments. The "OR groupId IS NULL" mirrors the break-glass in
	// AuthorizationServiceImpl.validateDepartmentSegregation, keeping who-gets-notified aligned with
	// who-can-actually-approve.
	@Query("SELECT DISTINCT u FROM User u " +
			"LEFT JOIN u.permissions p LEFT JOIN u.roles r LEFT JOIN r.permissions rp " +
			"WHERE u.participantId = :participantId AND (p.name = :permission OR rp.name = :permission) " +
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
