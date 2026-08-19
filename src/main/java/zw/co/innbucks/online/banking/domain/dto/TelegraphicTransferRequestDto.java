package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import zw.co.innbucks.core.dto.BaseDto;
import zw.co.innbucks.online.banking.domain.enums.AmountBasis;
import zw.co.innbucks.online.banking.domain.enums.ChargeType;
import zw.co.innbucks.online.banking.domain.enums.PaymentBasis;
import zw.co.innbucks.online.banking.domain.enums.PaymentType;
import zw.co.innbucks.online.banking.domain.enums.PurposeOfPayment;
import zw.co.innbucks.online.banking.domain.enums.SourceOfFunds;

/**
 * TT-specific form fields, nested on TransactionDto for TELEGRAPHIC transfers.
 * Cross-field/mandatory validation lives in TransactionServiceImpl (the rules depend on
 * the transfer type, which bean validation cannot see from here).
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class TelegraphicTransferRequestDto extends BaseDto {

	@Size(max = 2, message = "Beneficiary country must be a 2-letter ISO code")
	private String      beneficiaryCountry;
	@Size(max = 35)
	private String      beneficiaryTown;
	@Size(max = 70)
	private String      beneficiaryStreet;
	@Size(max = 35)
	private String      beneficiaryBuildingName;
	@Size(max = 35)
	private String      beneficiarySuburb;

	/** Human-readable country for display (derived from the ISO code; not persisted/sent). */
	public String getBeneficiaryCountryName() {
		return zw.co.innbucks.online.banking.util.CountryUtils.displayName(beneficiaryCountry);
	}
	@Size(max = 50)
	private String      branchCode;
	@Size(max = 50)
	private String      sortCode;

	private PurposeOfPayment purposeOfPayment;
	@Size(max = 35)
	private String      purposeCode;
	private ChargeType  chargeType;
	private PaymentBasis paymentBasis;
	private PaymentType paymentType;
	@Size(max = 100)
	private String      invoiceNo;
	@Size(max = 100)
	private String      billOfEntryNo;
	private Integer     deliveryPeriodDays;
	@Size(max = 10)
	private String      destinationCurrency;
	private SourceOfFunds sourceOfFunds;
	private AmountBasis amountBasis;

	@Size(max = 100)
	private String      beneficiaryBankCountry;

	private boolean     hasIntermediaryBank;
	private String      intermediaryBankName;
	@Size(max = 11)
	private String      intermediaryBankSwiftCode;
	@Size(max = 50)
	private String      intermediaryBankIban;
	@Size(max = 100)
	private String      intermediaryBankCountry;
}
