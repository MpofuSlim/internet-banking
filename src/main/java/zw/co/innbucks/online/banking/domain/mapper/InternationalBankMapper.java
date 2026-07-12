package zw.co.innbucks.online.banking.domain.mapper;

import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.online.banking.domain.dto.InternationalBankDto;
import zw.co.innbucks.online.banking.domain.model.InternationalBank;

@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true))
public abstract class InternationalBankMapper extends BaseMapper<InternationalBankDto, InternationalBank> {
}
