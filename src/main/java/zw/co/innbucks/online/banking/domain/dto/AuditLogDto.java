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
import zw.co.innbucks.online.banking.util.WebUtil;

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
	// The raw User-Agent (userAgent) is kept for forensics; device is it humanised for the screen.
	private String        device;
	// The session FINGERPRINT, never a raw JSESSIONID — the publisher hashes it before it is ever
	// stored (see AuditEventPublisher). Safe to ship: a hash cannot be replayed. It is here for its one
	// use, telling whether two records belong to the same login; sessionRef is a short form to show.
	private String        sessionRef;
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
				.device(WebUtil.getDeviceDetails(auditLog.getUserAgent()))
				.sessionRef(shortSessionRef(auditLog.getSessionId()))
				.result(auditLog.getResult())
				.failureReason(auditLog.getFailureReason())
				.details(auditLog.getDetails())
				.created(auditLog.getCreated())
				.build();
	}

	/**
	 * A short, readable slice of the session fingerprint — enough to eyeball whether two records share
	 * a session, without a wall of hex. Still just a hash; there is nothing to replay.
	 */
	private static String shortSessionRef(String fingerprint) {

		if (fingerprint == null || fingerprint.isBlank()) {
			return null;
		}
		return fingerprint.length() <= 12 ? fingerprint : fingerprint.substring(0, 12);
	}
}
