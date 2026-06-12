package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.domain.model.Role;

import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface RoleService extends JpaCrudService<Role> {

	List<Role> getAll();

	Optional<Role> getByName(String name);

	Role create(Role role);

	Role update(Role role);

	long countUsersWithRole(String roleId);

	/** Resolves back office permission enum names to rows; rejects unknown or non-back-office names. */
	Set<Permission> resolvePermissions(List<String> permissionNames);

}
