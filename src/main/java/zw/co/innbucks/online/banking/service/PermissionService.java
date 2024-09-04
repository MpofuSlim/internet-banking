package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.Permission;

import java.util.Optional;

public interface PermissionService extends JpaCrudService<Permission> {

	Optional<Permission> getPermissionByName(SystemPermission permission);
}
