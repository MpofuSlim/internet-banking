package zw.co.innbucks.online.banking.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.BeneficiaryStatus;
import zw.co.innbucks.online.banking.domain.enums.BeneficiaryType;
import zw.co.innbucks.online.banking.domain.model.Beneficiary;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface BeneficiaryRepository extends JpaCrudRepository<Beneficiary> {

	List<Beneficiary> findAllByClientIdOrderByCreatedDesc(String clientId);

	Optional<Beneficiary> findFirstByIdAndClientId(String id, String clientId);

	List<Beneficiary> findAllByClientIdAndStatusOrderByNameAsc(
			String clientId, BeneficiaryStatus status);

	List<Beneficiary> findAllByClientIdAndStatusAndTypeOrderByNameAsc(
			String clientId, BeneficiaryStatus status, BeneficiaryType type);

	long countByClientIdAndStatusIn(String clientId, List<BeneficiaryStatus> statuses);

	// Currency is part of the key: the same account can be a beneficiary in more than one currency
	// (e.g. a USD and a ZWG beneficiary for one account number), so the duplicate check is per-currency.
	boolean existsByClientIdAndAccountNumberAndTypeAndCurrencyAndStatusIn(
			String clientId, String accountNumber, BeneficiaryType type, Currency currency,
			List<BeneficiaryStatus> statuses);

	@Query("SELECT b FROM Beneficiary b WHERE b.clientId = :clientId AND (" +
			"LOWER(b.name) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(b.accountNumber) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(b.accountName) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(b.bankName) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\')")
	Page<Beneficiary> searchClientBeneficiaries(
			@Param("clientId") String clientId,
			@Param("search") String search,
			Pageable pageable);

	Page<Beneficiary> findAllByClientId(String clientId, Pageable pageable);

	/**
	 * Atomically bumps usage in the database so concurrent transactions to the same beneficiary
	 * can't lose increments (Beneficiary carries no @Version). Client-scoped so a guessed id can't
	 * touch another tenant's row. Returns rows affected (0 if no match) — callers treat usage as
	 * fire-and-forget. Skips the @PreUpdate audit hook by design; lastUsed is set explicitly here.
	 */
	@Modifying
	@Query("UPDATE Beneficiary b SET b.usageCount = b.usageCount + 1, b.lastUsed = :now " +
			"WHERE b.id = :id AND b.clientId = :clientId")
	int incrementUsage(@Param("id") String id, @Param("clientId") String clientId,
			@Param("now") LocalDateTime now);
}
