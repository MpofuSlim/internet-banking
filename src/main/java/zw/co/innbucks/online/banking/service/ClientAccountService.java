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

	List<ClientAccount> getClientReadOnlyAccounts(String clientId);

	BalanceInquiryResponse getAccountBalance(String clientId, String accountId);

	StatementDto getAccountStatement(String clientId, String accountId, Optional<LocalDate> startDateOptional,
	                                 Optional<LocalDate> endDateOptional);

	Optional<ClientAccount> getClientAccount(String clientId, String accountId);

	AccountDetailsDto getClientAccountDetails(String clientId, String accountId);

	long getNumberOfAccounts(String client);

	void unlinkAccount(String clientId, String accountId);

	boolean hasReadOnlyAccounts(String clientId);

}
