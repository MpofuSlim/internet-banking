package zw.co.innbucks.online.banking.domain.mapper;

import org.mapstruct.AfterMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.MappingTarget;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.online.banking.domain.dto.DebtorDto;
import zw.co.innbucks.online.banking.domain.enums.DebtorStatus;
import zw.co.innbucks.online.banking.domain.model.Debtor;
import zw.co.innbucks.online.banking.util.WebUtil;

@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true))
public abstract class DebtorMapper extends BaseMapper<DebtorDto, Debtor> {

	@AfterMapping
	public void afterMap(@MappingTarget Debtor debtor) {

		if (!StringUtils.hasText(debtor.getId())) {
			debtor.setStatus(DebtorStatus.ACTIVE);
			debtor.setCreatedByName(WebUtil.getUserFullName());
		}
	}
}
