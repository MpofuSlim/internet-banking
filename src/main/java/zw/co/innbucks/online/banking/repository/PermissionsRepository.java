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

	@Query(value = "select * from permissions where name like :permissionPrefix || '%'", nativeQuery = true)
	List<Permission> findAllByNameLike(@Param("permissionPrefix") String permissionPrefix);

	List<Permission> findAllByNameNotIn(List<SystemPermission> permission);

	long countAllByNameNotIn(List<SystemPermission> permission);

}
