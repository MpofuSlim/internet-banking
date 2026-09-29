package zw.co.innbucks.online.banking.domain.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** The answer to a ZIMRA taxpayer verification, shaped for the registration wizard. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ZimraTaxpayerDto {

	private String  tin;
	private String  taxpayerName;
	private boolean verified;
	private String  responseCode;
	private String  responseDescription;
	private String  reference;
}
