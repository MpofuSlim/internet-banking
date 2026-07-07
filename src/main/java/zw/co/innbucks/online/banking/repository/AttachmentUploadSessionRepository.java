package zw.co.innbucks.online.banking.repository;

import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.UploadSessionStatus;
import zw.co.innbucks.online.banking.domain.model.AttachmentUploadSession;

import java.time.LocalDateTime;
import java.util.List;

public interface AttachmentUploadSessionRepository extends JpaCrudRepository<AttachmentUploadSession> {

	List<AttachmentUploadSession> findAllByExpiresAtBeforeAndStatus(LocalDateTime cutoff, UploadSessionStatus status);
}
