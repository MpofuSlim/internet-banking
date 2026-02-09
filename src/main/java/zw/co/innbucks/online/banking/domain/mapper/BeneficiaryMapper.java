package zw.co.innbucks.online.banking.domain.mapper;

import org.mapstruct.AfterMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.MappingTarget;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.online.banking.domain.dto.BeneficiaryDto;
import zw.co.innbucks.online.banking.domain.enums.BeneficiaryStatus;
import zw.co.innbucks.online.banking.domain.enums.BeneficiaryType;
import zw.co.innbucks.online.banking.domain.model.Beneficiary;
import zw.co.innbucks.online.banking.service.AuthProfileService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.Optional;

@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true))
public abstract class BeneficiaryMapper extends BaseMapper<BeneficiaryDto, Beneficiary> {

	@Autowired
	AuthProfileService authProfileService;

	@AfterMapping
	public void afterMap(@MappingTarget Beneficiary beneficiary) {

		if (!StringUtils.hasText(beneficiary.getId())) {
			beneficiary.setClientId(WebUtil.getParticipantId());
			beneficiary.setInitiatedBy(WebUtil.getUserId());
			beneficiary.setInitiatorName(WebUtil.getUserFullName());
			beneficiary.setStatus(BeneficiaryStatus.INITIATED);
			beneficiary.setUsageCount(0);
		}

		// Enrich RTGS bank details from lookup
		if (beneficiary.getType() == BeneficiaryType.RTGS_TRANSFER
				&& StringUtils.hasText(beneficiary.getBankId())) {
			var banks = authProfileService.getBanksByTranType(Optional.empty());
			if (banks != null) {
				banks.stream()
						.filter(bank -> bank.getBin().equals(beneficiary.getBankId()))
						.findFirst()
						.ifPresent(bank -> {
							beneficiary.setBankName(bank.getName());
							beneficiary.setSwiftCode(bank.getSwiftCode());
						});
			}
		}
	}
}
