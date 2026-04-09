package zw.co.innbucks.online.banking.domain.dto;

import lombok.Data;

import java.util.List;

@Data
public class UtilityRegistrationRequest {

	private String       provider;
	private String       providerProduct;
	private String       destinationAccount;
	private String       participantId;
	private List<String> accountIds;
}
