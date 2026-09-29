package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import zw.co.innbucks.core.dto.BaseDto;
import zw.co.innbucks.online.banking.domain.enums.ZimraRegistrationStatus;

import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class ZimraRegistrationRequestDto extends BaseDto {

	private String                  tin;
	private String                  previousTin;
	private String                  taxpayerName;
	private String                  accountsSummary;
	private String                  previousAccountsSummary;
	private ZimraRegistrationStatus status;
	private String                  initiatorName;
	private LocalDateTime           processed;
	private String                  responseCode;
	private String                  responseDescription;
	private String                  upstreamReference;
	private boolean                 outcomeUnknown;
}
