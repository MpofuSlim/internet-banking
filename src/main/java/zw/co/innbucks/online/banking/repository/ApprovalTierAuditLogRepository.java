package zw.co.innbucks.online.banking.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.model.ApprovalTierAuditLog;

public interface ApprovalTierAuditLogRepository extends JpaCrudRepository<ApprovalTierAuditLog> {

	Page<ApprovalTierAuditLog> findAllByParticipantIdOrderByCreatedDesc(
			String participantId, Pageable pageable);

}
