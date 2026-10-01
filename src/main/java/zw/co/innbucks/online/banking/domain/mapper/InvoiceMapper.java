package zw.co.innbucks.online.banking.domain.mapper;

import org.mapstruct.AfterMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.MappingTarget;
import org.mapstruct.Named;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.online.banking.domain.dto.InvoiceDto;
import zw.co.innbucks.online.banking.domain.enums.InvoiceDecisionParty;
import zw.co.innbucks.online.banking.domain.enums.InvoiceStatus;
import zw.co.innbucks.online.banking.domain.model.Invoice;

import java.util.ArrayList;
import java.util.List;

import static zw.co.innbucks.core.util.Util.maskAccountNumber;

@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true))
public abstract class InvoiceMapper extends BaseMapper<InvoiceDto, Invoice> {

	// No domain-side stamping here: InvoiceDiscountingServiceImpl.initiate whitelist-copies the
	// client-suppliable fields onto a fresh entity and stamps identity/status itself, so a request
	// body carrying an id (or any privileged field) has nothing to bypass.

	/**
	 * The DEBTOR's copy. The anchor confirms the INVOICE — its number, amount, due date and documents —
	 * not the supplier's arrangement with the bank, so the quoted pricing, the settlement account, the
	 * recourse wording and the bank's own review fields are withheld. One place, so the list and the
	 * details page can never disagree about what the debtor may see.
	 * <p>
	 * {@code @Named}: without a qualifier MapStruct treats any {@code Invoice -> InvoiceDto} method as a
	 * candidate for the inherited list mapping and refuses to choose between this and mapFromDomain.
	 */
	@Named("forDebtor")
	public InvoiceDto mapForDebtor(Invoice invoice) {
		var dto = mapFromDomain(invoice);
		dto.setDiscountRate(null);
		dto.setFeeRate(null);
		dto.setDiscountAmount(null);
		dto.setFeeAmount(null);
		dto.setNetAmount(null);
		dto.setSettlementAccount(null);
		dto.setLoanAccount(null);
		dto.setRecourseTerms(null);
		dto.setApprovedAmount(null);
		dto.setAdjustmentReason(null);
		dto.setBoReviewedByName(null);
		dto.setBoApprovedByName(null);
		dto.setBoRejectedByName(null);
		dto.setBoRejectedReason(null);
		dto.setHoldReason(null);
		// what the bank sanctioned, charged and paid the supplier is the supplier's arrangement too
		dto.setBankApprovedLimit(null);
		dto.setBankChargeAmount(null);
		dto.setBankAvailableBalance(null);
		dto.setBankNetDisbursementAmount(null);
		dto.setDisbursedAmount(null);
		dto.setDisbursementReference(null);
		return dto;
	}

	@Named("forDebtorList")
	public List<InvoiceDto> mapForDebtorList(List<Invoice> invoices) {
		return invoices.stream().map(this::mapForDebtor).toList();
	}

	/**
	 * The SUPPLIER's copy. Its counterparty is the debtor COMPANY: which of the debtor's staff confirmed
	 * or declined is the debtor's own control detail (kept on the debtor's page, the bank's timeline and
	 * the audit trail) and is not disclosed to a third party (user, 2026-09-22). Both lists are rewritten
	 * to name the company; {@code rejectedByParty} tells the page to label the refusal as the debtor's.
	 * The debtor's decline PREPENDS its decider, so on a DEBTOR refusal the first rejectedBy entry is the
	 * debtor's person and anything after it was already there.
	 */
	@Named("forSupplier")
	public InvoiceDto mapForSupplier(Invoice invoice) {
		var dto = mapFromDomain(invoice);
		if (dto.getDebtorConfirmedBy() != null && !dto.getDebtorConfirmedBy().isEmpty()) {
			dto.setDebtorConfirmedBy(List.of(dto.getDebtorName()));
		}
		if (dto.getRejectedByParty() == InvoiceDecisionParty.DEBTOR
				&& dto.getRejectedBy() != null && !dto.getRejectedBy().isEmpty()) {
			var rejectedBy = new ArrayList<String>();
			rejectedBy.add(dto.getDebtorName());
			rejectedBy.addAll(dto.getRejectedBy().subList(1, dto.getRejectedBy().size()));
			dto.setRejectedBy(rejectedBy);
		}
		return dto;
	}

	@Named("forSupplierList")
	public List<InvoiceDto> mapForSupplierList(List<Invoice> invoices) {
		return invoices.stream().map(this::mapForSupplier).toList();
	}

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
