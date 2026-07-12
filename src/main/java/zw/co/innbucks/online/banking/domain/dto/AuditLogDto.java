package zw.co.innbucks.online.banking.domain.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditCategory;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.model.AuditLog;

import java.io.Serializable;
import java.time.LocalDateTime;

/** Serializable: the dashboard's recent-activity feed carries these inside the cached stats. */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuditLogDto implements Serializable {

	/** Pinned: these ride inside the cluster-wide Hazelcast audit-stats snapshot — see AuditDashboardStats. */
	private static final long serialVersionUID = 1L;

	private String        id;
	private String        userId;
	private String        username;
	private String        userFullName;
	private String        participantId;
	private String        participantName;
	private AuditAction   action;
	private AuditCategory category;
	private String        resourceType;
	private String        resourceId;
	private String        ipAddress;
	private String        userAgent;
	private String        sessionId;
	private AuditResult   result;
	private String        failureReason;
	private String        details;
	private LocalDateTime created;

	public static AuditLogDto from(AuditLog auditLog) {

		return AuditLogDto.builder()
				.id(auditLog.getId())
				.userId(auditLog.getUserId())
				.username(auditLog.getUsername())
				.userFullName(auditLog.getUserFullName())
				.participantId(auditLog.getParticipantId())
				.participantName(auditLog.getParticipantName())
				.action(auditLog.getAction())
				.category(auditLog.getCategory())
				.resourceType(auditLog.getResourceType())
				.resourceId(auditLog.getResourceId())
				.ipAddress(auditLog.getIpAddress())
				.userAgent(auditLog.getUserAgent())
				.sessionId(auditLog.getSessionId())
				.result(auditLog.getResult())
				.failureReason(auditLog.getFailureReason())
				.details(auditLog.getDetails())
				.created(auditLog.getCreated())
				.build();
	}
}
