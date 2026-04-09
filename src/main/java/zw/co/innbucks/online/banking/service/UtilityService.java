package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.online.banking.domain.dto.UtilityInquiryRequest;
import zw.co.innbucks.online.banking.domain.dto.UtilityRegistrationRequest;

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
	 * Back-office provider account registration.
	 * Resolves account IDs, calls provider (ADMIN / SIGN_UP / UTILITY),
	 * then updates local state (TIN on participant, flags on accounts).
	 */
	TransactionDto registerAccounts(UtilityRegistrationRequest request);
}
