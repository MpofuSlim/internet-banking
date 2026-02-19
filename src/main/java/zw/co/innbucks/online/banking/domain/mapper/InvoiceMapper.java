package zw.co.innbucks.online.banking.domain.mapper;

import org.mapstruct.AfterMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.MappingTarget;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.core.util.TransactionUtil;
import zw.co.innbucks.online.banking.domain.dto.InvoiceDto;
import zw.co.innbucks.online.banking.domain.enums.InvoiceStatus;
import zw.co.innbucks.online.banking.domain.model.Invoice;
import zw.co.innbucks.online.banking.util.WebUtil;

@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true))
public abstract class InvoiceMapper extends BaseMapper<InvoiceDto, Invoice> {

	@AfterMapping
	public void afterMap(@MappingTarget Invoice invoice) {
		if (!StringUtils.hasText(invoice.getId())) {
			invoice.setStatus(InvoiceStatus.INITIATED);
			invoice.setInitiatedBy(WebUtil.getUserId());
			invoice.setInitiatorName(WebUtil.getUserFullName());
			invoice.setClientId(WebUtil.getParticipantId());
			invoice.setReference(TransactionUtil.getStan());

			if (StringUtils.hasText(invoice.getNarration())) {
				invoice.setNarration(invoice.getNarration().trim());
			}
		}
	}
}
