package zw.co.innbucks.online.banking.domain.mapper;

import org.mapstruct.AfterMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.MappingTarget;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.online.banking.domain.dto.BeneficiaryDto;
import zw.co.innbucks.online.banking.domain.enums.BeneficiaryStatus;
import zw.co.innbucks.online.banking.domain.model.Beneficiary;
import zw.co.innbucks.online.banking.util.WebUtil;

@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true))
public abstract class BeneficiaryMapper extends BaseMapper<BeneficiaryDto, Beneficiary> {

	@AfterMapping
	public void afterMap(@MappingTarget Beneficiary beneficiary) {

		if (!StringUtils.hasText(beneficiary.getId())) {
			beneficiary.setClientId(WebUtil.getParticipantId());
			beneficiary.setInitiatedBy(WebUtil.getUserId());
			beneficiary.setInitiatorName(WebUtil.getUserFullName());
			beneficiary.setStatus(BeneficiaryStatus.INITIATED);
			beneficiary.setUsageCount(0);
		}
	}
}
