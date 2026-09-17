package zw.co.innbucks.online.banking.repository;

import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.model.DebtorSupplier;

import java.util.List;
import java.util.Optional;

@Repository
public interface DebtorSupplierRepository extends JpaCrudRepository<DebtorSupplier> {

	/** The anchor's whole list — the Approved Suppliers card on its invoice-discounting tab. */
	List<DebtorSupplier> findAllByDebtorParticipantIdOrderByCreatedAsc(String debtorParticipantId);

	/** Every anchor that lists this supplier — narrows the debtor picker and seeds the supplier's rates. */
	List<DebtorSupplier> findAllBySupplierParticipantIdOrderByCreatedAsc(String supplierParticipantId);

	/** The setup gate: has ANY anchor listed this corporate? Nobody is enabled as a supplier otherwise. */
	boolean existsBySupplierParticipantId(String supplierParticipantId);

	/** The submission gate: may this supplier discount an invoice against this debtor at all? */
	boolean existsByDebtorParticipantIdAndSupplierParticipantId(String debtorParticipantId,
	                                                            String supplierParticipantId);

	/**
	 * A list entry scoped to its anchor, so a remove aimed at one debtor's page can never take an entry
	 * off another debtor's list by id alone.
	 */
	Optional<DebtorSupplier> findFirstByIdAndDebtorParticipantId(String id, String debtorParticipantId);
}
