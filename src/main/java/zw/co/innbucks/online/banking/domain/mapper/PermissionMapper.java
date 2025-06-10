package zw.co.innbucks.online.banking.domain.mapper;

import org.mapstruct.AfterMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.MappingTarget;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.online.banking.domain.dto.PermissionDto;
import zw.co.innbucks.online.banking.domain.model.Permission;

import static zw.co.innbucks.online.banking.util.ServiceUtils.getPermissionDisplayText;

@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true))
public abstract class PermissionMapper extends BaseMapper<PermissionDto, Permission> {


	@AfterMapping
	public void afterMap(@MappingTarget PermissionDto permissionDto, Permission permission) {

		permissionDto.setName(getPermissionDisplayText(permission.getName()));
	}

}
