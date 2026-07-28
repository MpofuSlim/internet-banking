package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.dto.AttachmentCompleteResponse;
import zw.co.innbucks.online.banking.domain.dto.AttachmentDto;
import zw.co.innbucks.online.banking.domain.dto.AttachmentSessionRequest;
import zw.co.innbucks.online.banking.domain.dto.AttachmentSessionResponse;
import zw.co.innbucks.online.banking.domain.dto.AttachmentSessionStatusDto;
import zw.co.innbucks.online.banking.domain.enums.OwnerType;
import zw.co.innbucks.online.banking.domain.enums.UploadedRole;
import zw.co.innbucks.online.banking.domain.model.Attachment;

import java.io.InputStream;
import java.util.List;
import java.util.Optional;

public interface AttachmentService extends JpaCrudService<Attachment> {

	AttachmentSessionResponse createSession(AttachmentSessionRequest req, UploadedRole role);

	AttachmentSessionStatusDto getSessionStatus(String sessionId);

	void writeChunk(String sessionId, int chunkNumber, InputStream content, long contentLength);

	AttachmentCompleteResponse completeSession(String sessionId);

	AttachmentCompleteResponse completeSession(String sessionId, OwnerType ownerType, String ownerId);

	/**
	 * Binds an uploaded session to an owner, stamping the resulting attachment with a participant OTHER
	 * than the uploader's. Used when back office uploads a document that BELONGS to the client (the TT
	 * SWIFT settlement proof) — the client's participant is stamped so the client's participant-scoped
	 * document list and download see it, while the upload itself was performed by the back-office user.
	 */
	AttachmentCompleteResponse completeSession(String sessionId, OwnerType ownerType, String ownerId,
			String ownerParticipantId);

	void cancelSession(String sessionId);

	List<AttachmentDto> listFor(OwnerType ownerType, String ownerId, Optional<String> participantId);

	Attachment getForDownload(String attachmentId, Optional<String> participantId);

	InputStream openStream(Attachment attachment);

	/**
	 * Removes an attachment from view.
	 * <p>
	 * {@code actor} says which side is asking, and it is NOT decoration. A back-office upload is stamped
	 * with the CLIENT's participant so the client can download it, so a participant check alone lets the
	 * client delete the bank's own evidence. Back office, conversely, legitimately spans every client and
	 * is scoped by feature permission rather than by participant.
	 */
	void softDelete(String attachmentId, UploadedRole actor);
}
