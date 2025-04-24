package zw.co.innbucks.online.banking.domain.mapper;

import org.mapstruct.AfterMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.MappingTarget;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.online.banking.domain.dto.BatchDto;
import zw.co.innbucks.online.banking.domain.model.Batch;

import static zw.co.innbucks.core.util.Util.maskAccountNumber;

@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true))
public abstract class BatchMapper extends BaseMapper<BatchDto, Batch> {


	@AfterMapping
	public void afterMap(@MappingTarget BatchDto batchDto) {

		if (StringUtils.hasText(batchDto.getSourceAccount())) {
			batchDto.setSourceAccount(maskAccountNumber(batchDto.getSourceAccount(), '*'));
		}
	}

}
