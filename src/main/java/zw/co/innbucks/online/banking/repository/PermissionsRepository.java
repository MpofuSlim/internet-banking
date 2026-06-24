package zw.co.innbucks.online.banking.repository;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.Permission;

import java.util.List;

@Repository
public interface PermissionsRepository extends JpaCrudRepository<Permission> {

	Permission findFirstByName(SystemPermission permission);

	// Native query bypasses the entity's @Where(deleted is null), so the soft-delete filter must be
	// spelled out here or a retired permission would still be returned.
	@Query(value = "select * from permissions where name like :permissionPrefix || '%' and deleted is null",
			nativeQuery = true)
	List<Permission> findAllByNameLike(@Param("permissionPrefix") String permissionPrefix);

}
