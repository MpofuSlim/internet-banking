package zw.co.innbucks.online.banking.repository;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.AttachmentCategory;
import zw.co.innbucks.online.banking.domain.enums.OwnerType;
import zw.co.innbucks.online.banking.domain.enums.ScanStatus;
import zw.co.innbucks.online.banking.domain.model.Attachment;

import java.util.List;
import java.util.Optional;

public interface AttachmentRepository extends JpaCrudRepository<Attachment> {

	List<Attachment> findAllByOwnerTypeAndOwnerIdOrderByCreatedAsc(OwnerType ownerType, String ownerId);

	List<Attachment> findAllByOwnerTypeAndOwnerIdAndCategoryOrderByCreatedAsc(
			OwnerType ownerType, String ownerId, AttachmentCategory category);

	long countByOwnerTypeAndOwnerIdAndCategory(OwnerType ownerType, String ownerId, AttachmentCategory category);

	Optional<Attachment> findByIdAndParticipantId(String id, String participantId);

	@Query("SELECT COALESCE(SUM(a.sizeBytes), 0) FROM Attachment a WHERE a.participantId = :participantId")
	long sumSizeBytesByParticipantId(@Param("participantId") String participantId);

	List<Attachment> findAllByScanStatus(ScanStatus scanStatus);
}
