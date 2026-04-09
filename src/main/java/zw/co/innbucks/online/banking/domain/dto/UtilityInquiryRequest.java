package zw.co.innbucks.online.banking.domain.dto;

import lombok.Data;

@Data
public class UtilityInquiryRequest {

	private String provider;
	private String providerProduct;
	private String destinationAccount;
	private String currency;
}
