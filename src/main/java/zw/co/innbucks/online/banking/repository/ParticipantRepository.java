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

	// --- Invoice-discounting roles. The flags live on InvoiceDiscountingFacility (idc_facilities); a
	//     participant with no facility row is neither a supplier nor a debtor. ---

	String SUPPLIERS = "p.id IN (SELECT f.participantId FROM InvoiceDiscountingFacility f "
			+ "WHERE f.supplierEnabled = true AND f.deleted IS NULL)";
	String DEBTORS = "p.id IN (SELECT f.participantId FROM InvoiceDiscountingFacility f "
			+ "WHERE f.debtorEnabled = true AND f.deleted IS NULL)";
	String NAME_OR_EMAIL_MATCHES = "(LOWER(p.name) LIKE LOWER(CONCAT('%', :search, '%')) "
			+ "OR LOWER(p.email) LIKE LOWER(CONCAT('%', :search, '%')))";

	@Query("SELECT p FROM Participant p WHERE " + DEBTORS + " ORDER BY p.name ASC")
	List<Participant> findEnabledDebtors();

	@Query("SELECT p FROM Participant p WHERE " + DEBTORS + " AND p.id <> :excludeId ORDER BY p.name ASC")
	List<Participant> findEnabledDebtorsExcluding(@Param("excludeId") String excludeId);

	@Query("SELECT p FROM Participant p WHERE " + SUPPLIERS + " ORDER BY p.name ASC")
	List<Participant> findEnabledSuppliers();

	// --- Paginated discounting role queries (for BO server-side DataTables) ---

	@Query("SELECT p FROM Participant p WHERE " + SUPPLIERS)
	Page<Participant> findEnabledSuppliers(Pageable pageable);

	@Query("SELECT p FROM Participant p WHERE " + SUPPLIERS + " AND " + NAME_OR_EMAIL_MATCHES)
	Page<Participant> searchSuppliers(@Param("search") String search, Pageable pageable);

	@Query("SELECT p FROM Participant p WHERE " + DEBTORS)
	Page<Participant> findEnabledDebtors(Pageable pageable);

	@Query("SELECT p FROM Participant p WHERE " + DEBTORS + " AND " + NAME_OR_EMAIL_MATCHES)
	Page<Participant> searchDebtors(@Param("search") String search, Pageable pageable);

}
