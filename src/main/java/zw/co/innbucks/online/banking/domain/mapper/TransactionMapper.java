package zw.co.innbucks.online.banking.domain.mapper;

import org.mapstruct.AfterMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.MappingTarget;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.online.banking.domain.dto.TransactionDto;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.service.impl.UserService;
import zw.co.innbucks.online.banking.util.WebUtil;

import static zw.co.innbucks.core.util.Util.maskAccountNumber;

@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true))
public abstract class TransactionMapper extends BaseMapper<TransactionDto, Transaction> {

	@Autowired
	UserService userService;

	@AfterMapping
	public void afterMap(@MappingTarget Transaction transaction) {

		if (!StringUtils.hasText(transaction.getId())) {
			transaction.setStatus(TranStatus.PENDING);
			transaction.setInitiatedBy(WebUtil.getUserId());
			transaction.setInitiatorName(WebUtil.getUserFullName());
			transaction.setClientId(WebUtil.getParticipantId());

			if (StringUtils.hasText(transaction.getNarration())) {
				transaction.setNarration(transaction.getNarration().trim());
			}
		}
	}

	@AfterMapping
	public void afterMap(@MappingTarget TransactionDto transactionDto, Transaction transaction) {

		if (StringUtils.hasText(transaction.getSourceMsisdn())) {
			transactionDto.setSourceAccount(maskAccountNumber(transaction.getSourceMsisdn(), '*'));
		} else if (StringUtils.hasText(transactionDto.getSourceAccount())) {
			transactionDto.setSourceAccount(maskAccountNumber(transactionDto.getSourceAccount(), '*'));
		}

		transactionDto.setSourceAccountId(null);

	}
}
