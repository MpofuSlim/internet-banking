package zw.co.innbucks.online.banking.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.BeneficiaryStatus;
import zw.co.innbucks.online.banking.domain.enums.BeneficiaryType;
import zw.co.innbucks.online.banking.domain.model.Beneficiary;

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

	boolean existsByClientIdAndAccountNumberAndTypeAndStatusIn(
			String clientId, String accountNumber, BeneficiaryType type, List<BeneficiaryStatus> statuses);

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
}
