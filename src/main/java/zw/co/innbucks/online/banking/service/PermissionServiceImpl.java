package zw.co.innbucks.online.banking.service;

import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.repository.PermissionsRepository;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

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
	public List<Permission> getUserEligiblePermissions(String rolePrefix) {

		return repository.findAllByNameLike(rolePrefix);
	}

	@Override
	public List<Permission> getSystemPermissions() {

		return repository.findAllByNameNotIn(Arrays.asList(SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_BACK_OFFICE));
	}

	@Override
	public long getNumberOfPermissions() {

		return repository.countAllByNameNotIn(Arrays.asList(SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_BACK_OFFICE));
	}
}
