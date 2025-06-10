package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.Permission;

import java.util.List;
import java.util.Optional;

public interface PermissionService extends JpaCrudService<Permission> {

	long getNumberOfPermissions();

	Optional<Permission> getPermissionByName(SystemPermission permission);

	List<Permission> getUserEligiblePermissions(String rolePrefix);

	List<Permission> getSystemPermissions();

}
