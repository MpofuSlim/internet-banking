package zw.co.innbucks.online.banking.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.model.InternationalBank;

import java.util.Optional;

@Repository
public interface InternationalBankRepository extends JpaCrudRepository<InternationalBank> {

	Optional<InternationalBank> findFirstBySwiftCodeIgnoreCase(String swiftCode);

	/** Type-ahead search; caller escapes LIKE wildcards (ServiceUtils.escapeLikeWildcards). */
	@Query("SELECT b FROM InternationalBank b WHERE " +
			"LOWER(b.bankName) LIKE LOWER(CONCAT('%', :q, '%')) " +
			"OR LOWER(b.swiftCode) LIKE LOWER(CONCAT('%', :q, '%')) " +
			"OR LOWER(b.country) LIKE LOWER(CONCAT('%', :q, '%'))")
	Page<InternationalBank> search(@Param("q") String q, Pageable pageable);

	Page<InternationalBank> findAllBy(Pageable pageable);
}
