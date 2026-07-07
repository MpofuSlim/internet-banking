package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * One row of the international-bank import file. Expected header (column order matters
 * for headerless files): swiftCode,bankName,country,city,branch
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonPropertyOrder({"swiftCode", "bankName", "country", "city", "branch"})
public class InternationalBankCsvLine {

	private String swiftCode;
	private String bankName;
	private String country;
	private String city;
	private String branch;
}
