package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.online.banking.domain.dto.UtilityInquiryRequest;

import java.util.List;
import java.util.Map;

/**
 * Generic utility provider service. Wraps UtilityAggregatorClient with
 * server-side enforcement of messageType/extendedType/transactionType.
 */
public interface UtilityService {

	/**
	 * Client-facing inquiry. Backend forces REQUEST / ACCOUNT_INQUIRY / UTILITY.
	 */
	TransactionDto clientInquiry(UtilityInquiryRequest request);

	/**
	 * Back-office TIN/account verification. Backend forces AUTH / ACCOUNT_INQUIRY / UTILITY.
	 */
	TransactionDto backOfficeInquiry(UtilityInquiryRequest request);

	/**
	 * ZIMRA taxpayer verification for the client's own registration: the same AUTH / ACCOUNT_INQUIRY /
	 * product NONE call the back-office lookup makes, with provider and product fixed server-side so the
	 * browser never chooses them. {@code BILL_DETAILS} on a {@code 000} answer is the taxpayer name.
	 */
	TransactionDto verifyTaxpayer(String tin);

	/**
	 * ZIMRA SIGN_UP: nominate exactly {@code accounts} (each {@code accountNumber} + {@code currency}) as the
	 * accounts that may pay {@code tin}'s domestic tax. ADMIN / SIGN_UP / UTILITY, provider and product fixed.
	 * Pure wire call — the caller owns what happens to local records on the answer.
	 */
	TransactionDto registerTaxpayerAccounts(String tin, List<Map<String, String>> accounts);
}
