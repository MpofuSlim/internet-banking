package zw.co.innbucks.online.banking.repository;

import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.Permission;

@Repository
public interface PermissionsRepository extends JpaCrudRepository<Permission> {

	Permission findFirstByName(SystemPermission permission);

}
