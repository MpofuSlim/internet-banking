package zw.co.innbucks.online.banking.repository;

import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.ZimraRegistrationStatus;
import zw.co.innbucks.online.banking.domain.model.ZimraRegistrationRequest;

import java.util.List;
import java.util.Optional;

@Repository
public interface ZimraRegistrationRequestRepository extends JpaCrudRepository<ZimraRegistrationRequest> {

	/** Participant-scoped read: the approval hooks and cancel must never reach another company's request. */
	Optional<ZimraRegistrationRequest> findFirstByIdAndParticipantId(String id, String participantId);

	/** The one-in-flight rule: an earlier capture still awaiting confirmation is superseded by the next. */
	List<ZimraRegistrationRequest> findAllByParticipantIdAndStatus(String participantId, ZimraRegistrationStatus status);
}
