package zw.co.innbucks.online.banking.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.domain.model.Role;

import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface RoleService extends JpaCrudService<Role> {

	List<Role> getAll();

	Page<Role> getPaged(Pageable pageable);

	Page<Role> search(String search, Pageable pageable);

	Optional<Role> getByName(String name);

	Role create(Role role);

	Role update(Role role);

	long countUsersWithRole(String roleId);

	/** Live user count per role id, one query — the roles screen shows it per row. */
	java.util.Map<String, Long> getUserCountsByRole();

	/** Resolves back office permission enum names to rows; rejects unknown or non-back-office names. */
	Set<Permission> resolvePermissions(List<String> permissionNames);

}
