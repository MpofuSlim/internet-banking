package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.dto.UserRoleMatrix;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.Permission;

import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface PermissionService extends JpaCrudService<Permission> {

	long getNumberOfPermissions();

	Optional<Permission> getPermissionByName(SystemPermission permission);

	List<Permission> getUserEligiblePermissions(String rolePrefix);

	List<UserRoleMatrix> getUserRoleMatrix(Set<Permission> permissions);

	List<Permission> getSystemPermissions();

}
