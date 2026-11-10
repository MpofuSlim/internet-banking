package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * One account on a back-office capture of the bank's ZIMRA registration, as the SERVER's account inquiry
 * described it. The bank's accounts are not linked rows until ZIMRA says yes, so the capture has to carry
 * the numbers itself; everything but the number and the chosen branch comes from the inquiry, never from
 * the browser. The key order is fixed so the stored JSON reads the same on every node.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonPropertyOrder({"accountNumber", "branchCode", "holderName", "currency", "accountType", "branchName"})
public class ZimraCapturedAccountDto {

	private String accountNumber;
	/** The branch the account posts in: the inquiry's for a customer account, the one finance chose for a
	 *  general-ledger account (blank there means head office). */
	private String branchCode;
	private String holderName;
	private String currency;
	private String accountType;
	private String branchName;
}
