package zw.co.innbucks.online.banking.domain.mapper;

import org.mapstruct.AfterMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.online.banking.domain.dto.RoleDto;
import zw.co.innbucks.online.banking.domain.model.Role;

import java.util.Comparator;
import java.util.Objects;

@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true))
public abstract class RoleMapper extends BaseMapper<RoleDto, Role> {

	// dto.permissions are enum NAMES; the entity holds Permission rows. Name→row
	// resolution needs the database, so it lives in RoleService, not here.
	@Override
	@Mapping(target = "permissions", ignore = true)
	public abstract Role mapToDomain(RoleDto roleDto);

	@Override
	@Mapping(target = "permissions", ignore = true)
	public abstract RoleDto mapFromDomain(Role role);

	@AfterMapping
	public void afterMap(Role role, @MappingTarget RoleDto roleDto) {

		if (Objects.isNull(role.getPermissions())) {
			return;
		}
		roleDto.setPermissions(role.getPermissions().stream()
				.map(permission -> permission.getName().name())
				.sorted(Comparator.naturalOrder())
				.toList());
	}
}
