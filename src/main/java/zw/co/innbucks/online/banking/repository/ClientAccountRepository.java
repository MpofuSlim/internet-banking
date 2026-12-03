package zw.co.innbucks.online.banking.repository;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;

import java.util.List;
import java.util.Optional;

@Repository
public interface ClientAccountRepository extends JpaCrudRepository<ClientAccount> {

	List<ClientAccount> findAllByParticipantId(String participantId);

	List<ClientAccount> findAllByParticipantIdAndReadOnlyAccountIs(String participantId, boolean readOnly);

	/**
	 * Accounts that may source a cash request once the USD widening (ClientFeature.USD_CASH_REQUESTS)
	 * is on for the client: the read-only custodial baseline plus full-access BANK accounts in the
	 * widened currency — wallets are excluded (a NULL type reads as not-a-wallet, matching the
	 * "WALLET".equalsIgnoreCase filters on the transfer/payment pickers). Explicit JPQL — a
	 * derived-name OR cannot bracket the participant scope.
	 * Called by: ClientAccountServiceImpl.getCashRequestAccounts when the widening is enabled.
	 */
	@Query("SELECT a FROM ClientAccount a WHERE a.participantId = :participantId " +
			"AND (a.readOnlyAccount = true OR (a.currency = :currency " +
			"AND (a.accountType IS NULL OR UPPER(a.accountType) <> 'WALLET')))")
	List<ClientAccount> findAllCashRequestEligible(@Param("participantId") String participantId,
	                                               @Param("currency") Currency currency);

	@Query("SELECT COUNT(a) > 0 FROM ClientAccount a WHERE a.participantId = :participantId " +
			"AND (a.readOnlyAccount = true OR (a.currency = :currency " +
			"AND (a.accountType IS NULL OR UPPER(a.accountType) <> 'WALLET')))")
	boolean existsCashRequestEligible(@Param("participantId") String participantId,
	                                  @Param("currency") Currency currency);

	Optional<ClientAccount> findFirstByParticipantIdAndId(String participantId, String accountId);

	Optional<ClientAccount> findFirstByParticipantIdAndAccountNumber(String participantId, String accountNumber);

	long countAllByParticipantId(String participantId);

	boolean existsByParticipantIdAndReadOnlyAccountIsTrue(String participantId);

	List<ClientAccount> findAllByParticipantIdAndZimraTaxAccountTrue(String participantId);

	/** Every client the account is linked to, whichever client that is. */
	List<ClientAccount> findAllByAccountNumber(String accountNumber);
}
