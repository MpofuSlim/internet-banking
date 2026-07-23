package zw.co.innbucks.online.banking.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import zw.co.innbucks.online.banking.domain.model.NumberSequence;

import java.util.Optional;

public interface NumberSequenceRepository extends JpaRepository<NumberSequence, String> {

	/**
	 * Loads the counter row under a pessimistic write lock so a concurrent node blocks until this
	 * transaction commits — the guarantee that two nodes never issue the same number. MUST be called
	 * inside a transaction.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select n from NumberSequence n where n.name = :name")
	Optional<NumberSequence> findByNameForUpdate(@Param("name") String name);
}
