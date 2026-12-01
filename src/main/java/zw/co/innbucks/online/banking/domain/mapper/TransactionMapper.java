package zw.co.innbucks.online.banking.domain.mapper;

import org.mapstruct.AfterMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.MappingTarget;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.core.model.BankTranType;
import zw.co.innbucks.online.banking.domain.dto.TransactionDto;
import zw.co.innbucks.online.banking.domain.dto.TelegraphicTransferRequestDto;
import zw.co.innbucks.online.banking.domain.enums.DebitMode;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.domain.model.TelegraphicTransferRequest;
import zw.co.innbucks.online.banking.service.AuthProfileService;
import zw.co.innbucks.online.banking.util.SingleLegOutcome;
import zw.co.innbucks.online.banking.util.UtilityPaymentOutcome;
import zw.co.innbucks.online.banking.util.WalletLegOutcome;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.Optional;

import static zw.co.innbucks.core.util.Util.maskAccountNumber;

@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true))
public abstract class TransactionMapper extends BaseMapper<TransactionDto, Transaction> {

	@Autowired
	AuthProfileService authProfileService;

	@AfterMapping
	public void
	afterMap(@MappingTarget Transaction transaction) {

		if (!StringUtils.hasText(transaction.getId())) {
			transaction.setStatus(TranStatus.PENDING);
			transaction.setDebitMode(DebitMode.INDIVIDUAL);
			transaction.setInitiatedBy(WebUtil.getUserId());
			transaction.setInitiatorName(WebUtil.getUserFullName());
			transaction.setClientId(WebUtil.getParticipantId());

			if (StringUtils.hasText(transaction.getNarration())) {
				transaction.setNarration(transaction.getNarration().trim());
			}

			// RTGS and ZIPIT both carry a beneficiary bank (bin) — resolve its swift code so detail views
			// render consistently. Each validates against its own eligibility list. A bin that matches no
			// bank is left as it came here and REFUSED by TransactionServiceImpl.initiate
			// (validateBeneficiaryBank) — this mapper only enriches, it does not decide.
			if (ExtendedType.RTGS == transaction.getExtendedType()
					|| ExtendedType.ZIPIT == transaction.getExtendedType()) {
				var tranType = ExtendedType.ZIPIT == transaction.getExtendedType()
						? BankTranType.ZIPIT : BankTranType.RTGS;
				var banks = authProfileService.getBanksByTranType(Optional.of(tranType));
				var mappedBankOptional = banks.stream()
						.filter(bankDto -> bankDto.getBin().equalsIgnoreCase(transaction.getBeneficiaryBankId()))
						.findFirst();
				mappedBankOptional.ifPresent(bankDto -> transaction.setBeneficiaryBankSwiftCode(bankDto.getSwiftCode()));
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

		// The one place a page learns "outcome unknown": the predicates take the entity, which no page holds.
		transactionDto.setHeld(WalletLegOutcome.isHeld(transaction) || UtilityPaymentOutcome.isHeld(transaction)
				|| SingleLegOutcome.isHeld(transaction));

	}

	// Nested TT form data (TELEGRAPHIC only). Note: NO bank lookup for TELEGRAPHIC — the
	// RTGS-only guard above means a TT keeps the SWIFT code supplied by the DTO.
	public abstract TelegraphicTransferRequest mapTelegraphicTransferRequest(TelegraphicTransferRequestDto dto);

	public abstract TelegraphicTransferRequestDto mapTelegraphicTransferRequest(TelegraphicTransferRequest telegraphicTransferRequest);
}
