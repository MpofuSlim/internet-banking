package zw.co.innbucks.online.banking.domain.mapper;

import org.mapstruct.AfterMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.MappingTarget;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.online.banking.domain.dto.RecurringPaymentDto;
import zw.co.innbucks.online.banking.domain.enums.RecurringPaymentStatus;
import zw.co.innbucks.online.banking.domain.model.RecurringPayment;
import zw.co.innbucks.online.banking.util.WebUtil;

@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true))
public abstract class RecurringPaymentMapper extends BaseMapper<RecurringPaymentDto, RecurringPayment> {

	@AfterMapping
	public void afterMap(@MappingTarget RecurringPayment payment) {

		if (!StringUtils.hasText(payment.getId())) {
			payment.setClientId(WebUtil.getParticipantId());
			payment.setInitiatedBy(WebUtil.getUserId());
			payment.setInitiatorName(WebUtil.getUserFullName());
			payment.setStatus(RecurringPaymentStatus.INITIATED);
			payment.setCompletedOccurrences(0);
			payment.setCurrentRetryCount(0);
			payment.setConsecutiveFailures(0);
		}
	}
}
