package zw.co.innbucks.online.banking.domain.mapper;

import org.mapstruct.AfterMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.MappingTarget;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.online.banking.domain.dto.ServiceRequestDto;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.ServiceRequest;
import zw.co.innbucks.online.banking.util.WebUtil;

import static zw.co.innbucks.core.util.Util.maskAccountNumber;

@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true))
public abstract class ServiceRequestMapper extends BaseMapper<ServiceRequestDto, ServiceRequest> {

	@AfterMapping
	public void afterMap(@MappingTarget ServiceRequest request) {

		if (!StringUtils.hasText(request.getId())) {

			request.setStatus(TranStatus.PENDING);
			request.setInitiatedBy(WebUtil.getUserId());
			request.setInitiatorName(WebUtil.getUserFullName());
			request.setClientId(WebUtil.getParticipantId());

			if (StringUtils.hasText(request.getNarration())) {
				request.setNarration(request.getNarration().trim());
			}

			if (StringUtils.hasText(request.getDetails())) {
				request.setDetails(request.getDetails().trim());
			}

		}
	}

	@AfterMapping
	public void afterMap(@MappingTarget ServiceRequestDto requestDto) {

		if (StringUtils.hasText(requestDto.getSourceAccount())) {
			requestDto.setSourceAccount(maskAccountNumber(requestDto.getSourceAccount(), '*'));
		}

		if (StringUtils.hasText(requestDto.getFeeAccount())) {
			requestDto.setFeeAccount(maskAccountNumber(requestDto.getFeeAccount(), '*'));
		}
	}

}
