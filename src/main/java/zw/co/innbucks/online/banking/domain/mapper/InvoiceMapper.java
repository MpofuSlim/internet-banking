package zw.co.innbucks.online.banking.domain.mapper;

import org.mapstruct.AfterMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.MappingTarget;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.online.banking.domain.dto.InvoiceDto;
import zw.co.innbucks.online.banking.domain.model.Invoice;

import static zw.co.innbucks.core.util.Util.maskAccountNumber;

@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true))
public abstract class InvoiceMapper extends BaseMapper<InvoiceDto, Invoice> {

	// No domain-side stamping here: InvoiceDiscountingServiceImpl.initiate whitelist-copies the
	// client-suppliable fields onto a fresh entity and stamps identity/status itself, so a request
	// body carrying an id (or any privileged field) has nothing to bypass.

	@AfterMapping
	public void afterMap(@MappingTarget InvoiceDto dto) {
		if (StringUtils.hasText(dto.getSettlementAccount())) {
			dto.setSettlementAccount(maskAccountNumber(dto.getSettlementAccount(), '*'));
		}
	}
}
