package zw.co.innbucks.online.banking.domain.mapper;

import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.online.banking.domain.dto.GroupDto;
import zw.co.innbucks.online.banking.domain.model.Group;

@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true))
public abstract class GroupMapper extends BaseMapper<GroupDto, Group> {

}
