package zw.co.innbucks.online.banking.domain.mapper;

import org.mapstruct.AfterMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.MappingTarget;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.online.banking.domain.dto.InvoiceDto;
import zw.co.innbucks.online.banking.domain.enums.InvoiceStatus;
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

		// One authoritative client-facing status, derived here so the client list, the client
		// details page and any future surface can never tell different stories. ERROR alone is
		// ambiguous to a customer: after bank approval it means the payout is being re-driven
		// (nothing for them to do); before it, the submission itself failed and resubmitting is
		// the fix. Disbursement only ever runs on a bank-approved invoice, so boApprovedByName is
		// the discriminator.
		if (dto.getStatus() != null) {
			if (InvoiceStatus.ERROR == dto.getStatus()) {
				dto.setClientDisplayStatus(StringUtils.hasText(dto.getBoApprovedByName())
						? "PROCESSING_PAYOUT" : "SUBMISSION_FAILED");
			} else {
				dto.setClientDisplayStatus(dto.getStatus().name());
			}
		}
	}
}
