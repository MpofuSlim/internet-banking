package zw.co.innbucks.online.banking.domain.mapper;

import org.mapstruct.AfterMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.MappingTarget;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.online.banking.domain.dto.StandingOrderDto;
import zw.co.innbucks.online.banking.domain.enums.StandingOrderStatus;
import zw.co.innbucks.online.banking.domain.model.StandingOrder;
import zw.co.innbucks.online.banking.util.WebUtil;

import static zw.co.innbucks.core.util.Util.maskAccountNumber;

@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true))
public abstract class StandingOrderMapper extends BaseMapper<StandingOrderDto, StandingOrder> {

	@AfterMapping
	public void afterMap(@MappingTarget StandingOrder order) {

		if (!StringUtils.hasText(order.getId())) {
			order.setClientId(WebUtil.getParticipantId());
			order.setInitiatedBy(WebUtil.getUserId());
			order.setInitiatorName(WebUtil.getUserFullName());
			order.setStatus(StandingOrderStatus.INITIATED);
			order.setCompletedOccurrences(0);
			order.setCurrentRetryCount(0);
			order.setConsecutiveFailures(0);
		}
	}

	@AfterMapping
	public void afterMap(@MappingTarget StandingOrderDto dto, StandingOrder order) {

		if (StringUtils.hasText(dto.getSourceAccount())) {
			dto.setSourceAccount(maskAccountNumber(dto.getSourceAccount(), '*'));
		}
		dto.setSourceAccountId(null);
	}
}
