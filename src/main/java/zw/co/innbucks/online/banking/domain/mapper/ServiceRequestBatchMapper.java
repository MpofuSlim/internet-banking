package zw.co.innbucks.online.banking.domain.mapper;

import org.mapstruct.AfterMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.MappingTarget;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.online.banking.domain.dto.ServiceRequestBatchDto;
import zw.co.innbucks.online.banking.domain.model.ServiceRequestBatch;

import static zw.co.innbucks.core.util.Util.maskAccountNumber;

@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true))
public abstract class ServiceRequestBatchMapper extends BaseMapper<ServiceRequestBatchDto, ServiceRequestBatch> {

	// Mask account numbers on the way out — matches ServiceRequestMapper and BatchMapper so the batch
	// list/detail never expose the full source or fee account.
	@AfterMapping
	public void afterMap(@MappingTarget ServiceRequestBatchDto batchDto) {

		if (StringUtils.hasText(batchDto.getSourceAccount())) {
			batchDto.setSourceAccount(maskAccountNumber(batchDto.getSourceAccount(), '*'));
		}

		if (StringUtils.hasText(batchDto.getFeeAccount())) {
			batchDto.setFeeAccount(maskAccountNumber(batchDto.getFeeAccount(), '*'));
		}
	}

}
