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

	void cancelSession(String sessionId);

	List<AttachmentDto> listFor(OwnerType ownerType, String ownerId, Optional<String> participantId);

	Attachment getForDownload(String attachmentId, Optional<String> participantId);

	InputStream openStream(Attachment attachment);

	void softDelete(String attachmentId);
}
