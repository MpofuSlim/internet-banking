package zw.co.innbucks.online.banking.service.impl;

import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.ObjectUtils;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.PermissionScope;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.domain.model.Role;
import zw.co.innbucks.online.banking.repository.RoleRepository;
import zw.co.innbucks.online.banking.repository.UserRepository;
import zw.co.innbucks.online.banking.service.PermissionService;
import zw.co.innbucks.online.banking.service.RoleService;
import zw.co.innbucks.online.banking.util.ServiceUtils;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@Transactional
public class RoleServiceImpl extends AbstractJpaCrudService<Role> implements RoleService {

	final RoleRepository    roleRepository;
	final UserRepository    userRepository;
	final PermissionService permissionService;

	public RoleServiceImpl(RoleRepository roleRepository, UserRepository userRepository,
	                       PermissionService permissionService) {

		this.roleRepository = roleRepository;
		this.userRepository = userRepository;
		this.permissionService = permissionService;
	}

	@Override
	public JpaCrudRepository<Role> getRepository() {

		return roleRepository;
	}

	@Override
	@Transactional(readOnly = true)
	public List<Role> getAll() {

		return roleRepository.findAllByOrderByNameAsc();
	}

	@Override
	@Transactional(readOnly = true)
	public Page<Role> getPaged(Pageable pageable) {

		return roleRepository.findAll(pageable);
	}

	@Override
	@Transactional(readOnly = true)
	public Page<Role> search(String search, Pageable pageable) {

		return roleRepository.searchRoles(ServiceUtils.escapeLikeWildcards(search), pageable);
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<Role> getByName(String name) {

		return Optional.ofNullable(roleRepository.findFirstByName(name));
	}

	@Override
	public Role postIfNotFound(Role role) {

		Role existing = roleRepository.findFirstByName(role.getName());
		return Objects.isNull(existing) ? roleRepository.saveAndFlush(role) : existing;
	}

	@Override
	@SneakyThrows
	public Role create(Role role) {

		validateNameAndPermissions(role);

		if (roleRepository.existsByName(role.getName())) {
			throw new ValidationException(String.format("A role named '%s' already exists", role.getName()));
		}

		// Roles created through the API are always custom — only seeding makes system roles
		role.setSystemRole(false);
		return post(role);
	}

	@Override
	@SneakyThrows
	public Role update(Role role) {

		Role existing = get(role.getId())
				.orElseThrow(() -> new ValidationException("Role not found"));

		if (existing.isSystemRole() && !existing.getName().equals(role.getName())) {
			throw new ValidationException("System role names cannot be changed");
		}

		validateNameAndPermissions(role);

		boolean nameChanged = !existing.getName().equals(role.getName());
		if (nameChanged && roleRepository.existsByName(role.getName())) {
			throw new ValidationException(String.format("A role named '%s' already exists", role.getName()));
		}

		existing.setName(role.getName());
		existing.setDescription(role.getDescription());
		existing.setPermissions(role.getPermissions());
		return put(existing);
	}

	@Override
	@SneakyThrows
	public void delete(String id) {

		Role existing = get(id)
				.orElseThrow(() -> new ValidationException("Role not found"));

		if (existing.isSystemRole()) {
			throw new ValidationException("System roles cannot be deleted");
		}

		// Count-then-delete has a TOCTOU window: a role could be assigned to a user between this
		// check and the soft-delete, orphaning that user_roles row to a deleted role. The effect is
		// fail-safe — an orphaned link silently drops authority (it never grants extra), and role
		// administration is a rare, single-admin operation — so this is left as a documented
		// precondition rather than taking a pessimistic lock. Revisit with SELECT ... FOR UPDATE on
		// the role if concurrent role assignment ever becomes a real workload.
		long usersHoldingRole = countUsersWithRole(id);
		if (usersHoldingRole > 0) {
			throw new ValidationException(String.format(
					"Cannot delete role '%s' while %d user(s) hold it", existing.getName(), usersHoldingRole));
		}

		super.delete(id);
	}

	@Override
	@Transactional(readOnly = true)
	public long countUsersWithRole(String roleId) {

		return userRepository.countAllByRoles_Id(roleId);
	}

	@Override
	@Transactional(readOnly = true)
	public Map<String, Long> getUserCountsByRole() {

		return userRepository.countUsersGroupedByRole().stream()
				.collect(Collectors.toMap(row -> (String) row[0], row -> (Long) row[1]));
	}

	@Override
	@SneakyThrows
	@Transactional(readOnly = true)
	public Set<Permission> resolvePermissions(List<String> permissionNames) {

		var permissions = new HashSet<Permission>();

		for (String name : permissionNames) {
			SystemPermission systemPermission;
			try {
				systemPermission = SystemPermission.valueOf(name);
			} catch (IllegalArgumentException e) {
				throw new ValidationException(String.format("Unknown permission: %s", name));
			}

			if (PermissionScope.BACK_OFFICE != systemPermission.getScope()) {
				throw new ValidationException(
						String.format("%s is not a back office permission", name));
			}

			permissionService.getPermissionByName(systemPermission).ifPresent(permissions::add);
		}

		return permissions;
	}

	@SneakyThrows
	private void validateNameAndPermissions(Role role) {

		if (ObjectUtils.isEmpty(role.getName()) || ObjectUtils.isEmpty(role.getName().trim())) {
			throw new ValidationException("Role name is required");
		}

		if (ObjectUtils.isEmpty(role.getPermissions())) {
			throw new ValidationException("A role must have at least one permission");
		}

		boolean onlyBackOfficePermissions = role.getPermissions().stream()
				.allMatch(p -> PermissionScope.BACK_OFFICE == p.getName().getScope());
		if (!onlyBackOfficePermissions) {
			throw new ValidationException("Roles can only contain back office permissions");
		}
	}
}
