package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.validation.Valid;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import zw.co.innbucks.core.dto.BaseDto;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.NotificationReviewReasonCode;
import zw.co.innbucks.online.banking.domain.enums.NotificationStatus;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.enums.TranType;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class TransactionDto extends BaseDto {

	@Enumerated(EnumType.STRING)
	private TranType      type;
	private BigDecimal    amount;
	@Enumerated(EnumType.STRING)
	private TranStatus    status;
	private String        clientId;
	private String        batchId;
	private String        standingOrderId;
	@Enumerated(EnumType.STRING)
	private Currency      currency;
	private String        reference;
	private String        upstreamReference;
	private String        narration;
	private String        initiatedBy;
	private String        initiatorName;
	private List<String>  approvedBy;
	private List<String>  rejectedBy;
	private LocalDateTime processed;
	@Enumerated(EnumType.STRING)
	private ExtendedType  extendedType;
	private String        sourceAccount;
	private String        sourceAccountName;
	private String        sourceAccountBranch;
	private String        sourceAccountId;
	private String        beneficiaryAccount;
	private String        beneficiaryAccountBranch;
	private String        beneficiaryName;
	private String        beneficiaryMsisdn;
	private String        beneficiaryBankName;
	private String        beneficiaryBankId;
	private String        beneficiaryBankSwiftCode;
	private String        beneficiaryId;
	private boolean       saveAsBeneficiary;
	private String        beneficiaryAlias;
	private String        provider;
	private String        providerProduct;
	private String        msisdn;
	private String        responseCode;
	private String        responseDescription;
	/**
	 * DISPLAY ONLY: the outcome is not known yet (a held wallet leg, utility payment or single-request transfer). Set by
	 * the mapper from the entity predicates, so a page never re-derives it from status and codes.
	 * Never read from a request and never stored.
	 */
	private boolean       held;
	private String        rejectedReason;
	private boolean       imttWaived;
	private String        imttWaiverReason;
	private boolean       beneficiaryDetailsOnStatement;

	// STP notification fields
	@Enumerated(EnumType.STRING)
	private NotificationStatus             notificationStatus;
	private String                         notificationReference;
	@Enumerated(EnumType.STRING)
	private NotificationReviewReasonCode   notificationReviewReasonCode;
	private String                         notificationReviewedBy;
	private LocalDateTime                  notificationReviewedAt;
	private String                         notificationReviewReason;

	// TELEGRAPHIC only — the TT form fields plus the upload-first attachment sessions
	// completed atomically at initiation.
	@Valid
	private TelegraphicTransferRequestDto                   telegraphicTransferRequest;
	private List<String>                   attachmentSessionIds;

}
