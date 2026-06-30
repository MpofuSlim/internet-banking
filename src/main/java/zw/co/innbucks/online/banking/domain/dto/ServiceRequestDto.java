package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.Convert;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import zw.co.innbucks.core.dto.BaseDto;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.domain.enums.RequestType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.util.StringListConverter;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class ServiceRequestDto extends BaseDto {

	private String       clientId;
	private String       batchId;
	@Enumerated(EnumType.STRING)
	private RequestType  type;
	@Enumerated(EnumType.STRING)
	private TranStatus   status;
	private String       sourceAccount;
	private String       feeAccount;
	private String       narration;
	private BigDecimal   amount;
	@Enumerated(EnumType.STRING)
	private Currency     currency;
	private String       details;
	private String       reference;
	private String       initiatedBy;
	private String       initiatorName;
	@Convert(converter = StringListConverter.class)
	private List<String> approvedBy = new ArrayList<>();
	@Convert(converter = StringListConverter.class)
	private List<String> rejectedBy = new ArrayList<>();
	@Convert(converter = StringListConverter.class)
	private List<String> notificationEmails = new ArrayList<>();
	private String       rejectedReason;
	private String       responseCode;
	private String       responseDescription;

}
