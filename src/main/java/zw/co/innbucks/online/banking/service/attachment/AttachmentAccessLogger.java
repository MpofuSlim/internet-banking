package zw.co.innbucks.online.banking.service.attachment;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import zw.co.innbucks.online.banking.domain.model.Attachment;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.online.banking.util.WebUtil;

@Slf4j
@Component
public class AttachmentAccessLogger {

	public enum Kind {
		DOWNLOAD,
		PREVIEW,
		URL_ISSUED,
		UPLOAD,
		SOFT_DELETE
	}

	public void log(Attachment a, Kind kind) {
		log(a, WebUtil.getCurrentUser(), kind);
	}

	public void log(Attachment a, AuthenticatedUser user, Kind kind) {

		String userId    = user == null ? "anon" : user.getId();
		String userRole  = user == null ? "anon" : firstAuthority(user);
		String remoteIp  = WebUtil.getClientIpAddress();

		log.info("kind={} attachmentId={} ownerType={} ownerId={} category={} accessedBy={} "
		         + "accessedRole={} participantId={} remoteIp={} contentType={} sizeBytes={}",
				kind, a.getId(), a.getOwnerType(), a.getOwnerId(), a.getCategory(),
				userId, userRole, a.getParticipantId(), remoteIp,
				a.getContentType(), a.getSizeBytes());
	}

	private String firstAuthority(AuthenticatedUser user) {
		if (user.getAuthorities() == null || user.getAuthorities().isEmpty()) {
			return "none";
		}
		return user.getAuthorities().iterator().next().getAuthority();
	}
}
