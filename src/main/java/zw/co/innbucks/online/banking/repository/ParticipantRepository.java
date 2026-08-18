package zw.co.innbucks.online.banking.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.model.Participant;

import java.util.List;

@Repository
public interface ParticipantRepository extends JpaCrudRepository<Participant> {

	Participant findFirstByName(String name);

	/**
	 * Name uniqueness is a CORPORATE rule, so it must only look at corporates. Individuals are people —
	 * duplicate personal names are legitimate and deliberately allowed — and a type-blind lookup would let
	 * an onboarded "John Moyo" block a corporate of the same name, with an error naming a client the
	 * operator cannot even see on the corporates screen.
	 */
	Participant findFirstByNameAndParticipantType(String name, ParticipantType participantType);

	long countAllByParticipantType(ParticipantType participantType);

	List<Participant> findAllByParticipantType(ParticipantType type);

	Page<Participant> findAllByParticipantType(ParticipantType type, Pageable pageable);

	Page<Participant> findAllByParticipantTypeAndNameContainingIgnoreCase(
			ParticipantType type,
			String name,
			Pageable pageable
	);

	List<Participant> findAllByInvoiceDiscountingDebtorEnabledTrueOrderByNameAsc();

	List<Participant> findAllByInvoiceDiscountingDebtorEnabledTrueAndIdNotOrderByNameAsc(String excludeId);

	List<Participant> findAllByInvoiceDiscountingSupplierEnabledTrueOrderByNameAsc();

	// --- Paginated discounting role queries (for BO server-side DataTables) ---

	Page<Participant> findAllByInvoiceDiscountingSupplierEnabledTrue(Pageable pageable);

	@Query("SELECT p FROM Participant p WHERE p.invoiceDiscountingSupplierEnabled = true " +
			"AND (LOWER(p.name) LIKE LOWER(CONCAT('%', :search, '%')) " +
			"OR LOWER(p.email) LIKE LOWER(CONCAT('%', :search, '%')))")
	Page<Participant> searchSuppliers(@Param("search") String search, Pageable pageable);

	Page<Participant> findAllByInvoiceDiscountingDebtorEnabledTrue(Pageable pageable);

	@Query("SELECT p FROM Participant p WHERE p.invoiceDiscountingDebtorEnabled = true " +
			"AND (LOWER(p.name) LIKE LOWER(CONCAT('%', :search, '%')) " +
			"OR LOWER(p.email) LIKE LOWER(CONCAT('%', :search, '%')))")
	Page<Participant> searchDebtors(@Param("search") String search, Pageable pageable);

}
