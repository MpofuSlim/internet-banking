package zw.co.innbucks.online.banking.repository;

import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.model.InvoiceDiscountingFacility;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface InvoiceDiscountingFacilityRepository extends JpaCrudRepository<InvoiceDiscountingFacility> {

	Optional<InvoiceDiscountingFacility> findFirstByParticipantId(String participantId);

	/** One read for a page of participants — the back-office lists map a page at a time. */
	List<InvoiceDiscountingFacility> findAllByParticipantIdIn(Collection<String> participantIds);

	boolean existsByParticipantIdAndSupplierEnabledTrue(String participantId);

	boolean existsByParticipantIdAndDebtorEnabledTrue(String participantId);
}
