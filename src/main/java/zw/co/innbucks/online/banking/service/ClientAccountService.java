package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.core.dto.AccountDetailsDto;
import zw.co.innbucks.core.dto.profile.BalanceInquiryResponse;
import zw.co.innbucks.core.dto.profile.StatementDto;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ClientAccountService extends JpaCrudService<ClientAccount> {

	List<ClientAccount> getClientAccounts(String clientId, boolean excludeReadOnlyAccounts);

	BalanceInquiryResponse getAccountBalance(String clientId, String accountId);

	StatementDto getAccountStatement(String clientId, String accountId, Optional<LocalDate> startDateOptional,
	                                 Optional<LocalDate> endDateOptional);

	Optional<ClientAccount> getClientAccount(String clientId, String accountId);

	AccountDetailsDto getClientAccountDetails(String clientId, String accountId);

	long getNumberOfAccounts(String client);

	void unlinkAccount(String clientId, String accountId);

	/**
	 * Accounts allowed to SOURCE a cash request for this client. Baseline: read-only custodial
	 * accounts. When {@code ClientFeature.USD_CASH_REQUESTS} is on for the client, widened to include
	 * full-access USD (FCA) bank accounts — wallets stay excluded. Feeds the request-account pickers;
	 * switching the feature off restores the custodial-only behaviour with no code change.
	 */
	List<ClientAccount> getCashRequestAccounts(String clientId);

	/** Whether the client holds any account {@link #getCashRequestAccounts} would return — gates the sidebar links. */
	boolean hasCashRequestAccounts(String clientId);

	/**
	 * Whether THIS account may source a cash request — the server-side half of the gate, checked at
	 * initiation in the service-request flows. Same rule as {@link #getCashRequestAccounts}, so a
	 * picked account can never be refused on submit.
	 */
	boolean isCashRequestEligible(ClientAccount account);

	/**
	 * Accounts a corporate may nominate to pay its ZIMRA domestic tax: bank accounts only (a wallet has its
	 * own rails) and not read-only. The registration page offers these and the registration service refuses
	 * anything else, so a picked account can never be refused on save. Soft delete is the only liveness
	 * filter an account has, and the entity's {@code @Where} already applies it.
	 */
	List<ClientAccount> getZimraEligibleAccounts(String participantId);

	/** The client's account by number — what a persisted transaction carries once its id is gone. */
	Optional<ClientAccount> getClientAccountByNumber(String participantId, String accountNumber);

}
