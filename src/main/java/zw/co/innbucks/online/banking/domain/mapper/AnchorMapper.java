package zw.co.innbucks.online.banking.domain.mapper;

import org.mapstruct.AfterMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.MappingTarget;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.online.banking.domain.dto.AnchorDto;
import zw.co.innbucks.online.banking.domain.enums.AnchorStatus;
import zw.co.innbucks.online.banking.domain.model.Anchor;
import zw.co.innbucks.online.banking.util.WebUtil;

@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true))
public abstract class AnchorMapper extends BaseMapper<AnchorDto, Anchor> {

	@AfterMapping
	public void afterMap(@MappingTarget Anchor anchor) {

		if (!StringUtils.hasText(anchor.getId())) {
			anchor.setStatus(AnchorStatus.ACTIVE);
			anchor.setCreatedByName(WebUtil.getUserFullName());
		}
	}
}
