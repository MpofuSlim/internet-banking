package zw.co.innbucks.online.banking.service.impl;

import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.stereotype.Service;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.dto.UserRoleMatrix;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.repository.PermissionsRepository;
import zw.co.innbucks.online.banking.service.PermissionService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.ROLE_CLIENT;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getPermissionDisplayText;

@Slf4j
@Service
@Transactional
public class PermissionServiceImpl extends AbstractJpaCrudService<Permission> implements PermissionService {

	final PermissionsRepository repository;

	public PermissionServiceImpl(PermissionsRepository repository) {

		this.repository = repository;
	}

	@Override
	public JpaCrudRepository<Permission> getRepository() {

		return repository;
	}

	@Override
	public Permission postIfNotFound(Permission permission) {

		Optional<Permission> roleOptional = getPermissionByName(permission.getName());
		return roleOptional.orElseGet(() -> repository.saveAndFlush(permission));
	}

	@Override
	@Cacheable(value = "permissionsCache")
	public Optional<Permission> getPermissionByName(SystemPermission permissionName) {

		Permission permission = repository.findFirstByName(permissionName);
		return Objects.isNull(permission) ? Optional.empty() : Optional.of(permission);
	}

	@Override
	@Cacheable(value = "eligiblePermissions", key = "#rolePrefix")
	@Transactional(readOnly = true)
	public List<Permission> getUserEligiblePermissions(String rolePrefix) {

		return repository.findAllByNameLike(rolePrefix);
	}

	@Override
	@Transactional(readOnly = true)
	public Set<Permission> resolveClientPermissions(Set<String> suffixes) throws ValidationException {

		var requested = new HashSet<String>(suffixes == null ? Set.of() : suffixes);

		for (String suffix : requested) {
			if (!VALID_CLIENT_PERMISSION_SUFFIXES.contains(suffix)) {
				throw new ValidationException("Invalid permission for client user: " + suffix);
			}
		}

		// Seeing the transactions is the floor for acting on them: granting INITIATE or APPROVE without
		// VIEW_TRANSACTIONS would leave an approver staring at an empty list.
		if (requested.contains("INITIATE_TRANSACTION") || requested.contains("APPROVE_TRANSACTION")) {
			requested.add("VIEW_TRANSACTIONS");
		}

		var resolved = new HashSet<Permission>();

		// ROLE_CLIENT is the base membership, not a capability — the ticked boxes never include it, and
		// without it the mandate grants nothing at all.
		getPermissionByName(ROLE_CLIENT).ifPresent(resolved::add);

		requested.forEach(suffix ->
				getPermissionByName(SystemPermission.valueOf("ROLE_CLIENT_" + suffix)).ifPresent(resolved::add));

		return resolved;
	}

	/**
	 * Client users only — back office users hold permissions through roles and
	 * are managed on the admin roles screens instead.
	 */
	@Override
	@Transactional(readOnly = true)
	public List<UserRoleMatrix> getUserRoleMatrix(Set<Permission> permissions) {

		var userRolesMatrix = new ArrayList<UserRoleMatrix>();
		List<Permission> userEligiblePermissions =
				this.getUserEligiblePermissions(String.valueOf(ROLE_CLIENT));

		userEligiblePermissions.stream().filter(permission -> ROLE_CLIENT != permission.getName())
				.forEach(permission -> {
					// Extract suffix from enum name: ROLE_CLIENT_ACCOUNT_BALANCE → ACCOUNT_BALANCE
					String suffix = permission.getName().name()
							.replace("ROLE_CLIENT_", "");

					var userRoleMatrix = UserRoleMatrix.builder()
							.name(getPermissionDisplayText(permission.getName()))
							.description(permission.getDescription())
							.assigned(WebUtil.hasPermission(permission.getName(), permissions))
							.permissionSuffix(suffix)
							.build();

					if (SystemPermission.ROLE_CLIENT_VIEW_TRANSACTIONS == permission.getName() &&
							(WebUtil.hasPermission(ROLE_CLIENT_INITIATE_TRANSACTION, permissions) ||
									WebUtil.hasPermission(ROLE_CLIENT_APPROVE_TRANSACTION, permissions))) {
						userRoleMatrix.setAssigned(true);
					}
					userRolesMatrix.add(userRoleMatrix);
				});

		return userRolesMatrix;
	}

}
