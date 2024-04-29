package zw.co.innbucks.web.banking.domain.mapper;

import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.web.banking.domain.dto.TransactionDto;
import zw.co.innbucks.web.banking.domain.model.Transaction;

@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true))
public abstract class TransactionMapper extends BaseMapper<TransactionDto, Transaction> {

}
