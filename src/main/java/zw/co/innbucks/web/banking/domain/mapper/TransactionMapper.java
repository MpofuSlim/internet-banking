package zw.co.innbucks.web.banking.domain.mapper;

import org.mapstruct.AfterMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.MappingTarget;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.web.banking.domain.dto.TransactionDto;
import zw.co.innbucks.web.banking.domain.enums.TranStatus;
import zw.co.innbucks.web.banking.domain.model.Transaction;
import zw.co.innbucks.web.banking.service.UserService;
import zw.co.innbucks.web.banking.util.WebUtil;

@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true))
public abstract class TransactionMapper extends BaseMapper<TransactionDto, Transaction> {

	@Autowired
	UserService userService;

	@AfterMapping
	public void afterMap(@MappingTarget Transaction transaction) {

		if (!StringUtils.hasText(transaction.getId())) {
			transaction.setStatus(TranStatus.PENDING);
			transaction.setInitiatedBy(WebUtil.getUserId());
			transaction.setClientId(WebUtil.getParticipantId());
		}
	}

	@AfterMapping
	public void afterMap(@MappingTarget TransactionDto transactionDto) {

		if (StringUtils.hasText(transactionDto.getInitiatedBy())) {
			var userOptional = userService.getUserById(transactionDto.getInitiatedBy());

			userOptional.ifPresent(user -> transactionDto.setInitiatorName(
					String.format("%s %s", user.getFirstName(), user.getLastName())));
		}
	}
}
