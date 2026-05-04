package zw.co.innbucks.online.banking.service.impl;

import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.stereotype.Service;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.dto.UserRoleMatrix;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.repository.PermissionsRepository;
import zw.co.innbucks.online.banking.service.PermissionService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.ROLE_BACK_OFFICE;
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
	public List<UserRoleMatrix> getUserRoleMatrix(Set<Permission> permissions) {

		var userRolesMatrix = new ArrayList<UserRoleMatrix>();
		List<Permission> userEligiblePermissions;

		if (WebUtil.hasPermission(ROLE_CLIENT, permissions)) {
			userEligiblePermissions =
					this.getUserEligiblePermissions(String.valueOf(ROLE_CLIENT));

		} else {
			userEligiblePermissions =
					this.getUserEligiblePermissions(String.valueOf(ROLE_BACK_OFFICE));
		}

		userEligiblePermissions.stream().filter(permission -> ROLE_CLIENT != permission.getName()
						&& ROLE_BACK_OFFICE != permission.getName())
				.forEach(permission -> {
					// Extract suffix from enum name: ROLE_CLIENT_ACCOUNT_BALANCE → ACCOUNT_BALANCE
					String suffix = permission.getName().name()
							.replace("ROLE_CLIENT_", "")
							.replace("ROLE_BACK_OFFICE_", "");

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

	@Override
	@Transactional(readOnly = true)
	public List<Permission> getSystemPermissions() {

		return repository.findAllByNameNotIn(Arrays.asList(SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_BACK_OFFICE));
	}

	@Override
	@Transactional(readOnly = true)
	public long getNumberOfPermissions() {

		return repository.countAllByNameNotIn(Arrays.asList(SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_BACK_OFFICE));
	}
}
