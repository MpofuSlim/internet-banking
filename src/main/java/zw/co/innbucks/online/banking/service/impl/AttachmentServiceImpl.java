package zw.co.innbucks.online.banking.service.impl;

import jakarta.transaction.Transactional;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import zw.co.innbucks.online.banking.config.AttachmentsConfig;
import zw.co.innbucks.core.exception.ResourceNotFoundException;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.dto.AttachmentCompleteResponse;
import zw.co.innbucks.online.banking.domain.dto.AttachmentDto;
import zw.co.innbucks.online.banking.domain.dto.AttachmentSessionRequest;
import zw.co.innbucks.online.banking.domain.dto.AttachmentSessionResponse;
import zw.co.innbucks.online.banking.domain.dto.AttachmentSessionStatusDto;
import zw.co.innbucks.online.banking.domain.enums.AttachmentCategory;
import zw.co.innbucks.online.banking.domain.enums.OwnerType;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.enums.ScanStatus;
import zw.co.innbucks.online.banking.domain.enums.UploadSessionStatus;
import zw.co.innbucks.online.banking.domain.enums.UploadedRole;
import zw.co.innbucks.online.banking.domain.model.Attachment;
import zw.co.innbucks.online.banking.domain.model.AttachmentUploadSession;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.repository.AttachmentRepository;
import zw.co.innbucks.online.banking.repository.TransactionRepository;
import zw.co.innbucks.online.banking.repository.AttachmentUploadSessionRepository;
import zw.co.innbucks.online.banking.service.AttachmentService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.attachment.AssembledChunkStream;
import zw.co.innbucks.online.banking.service.attachment.AttachmentAccessLogger;
import zw.co.innbucks.online.banking.service.attachment.AttachmentConstants;
import zw.co.innbucks.online.banking.service.attachment.AttachmentPolicies;
import zw.co.innbucks.online.banking.service.attachment.CategoryPolicy;
import zw.co.innbucks.online.banking.service.attachment.MagicByteSniffer;
import zw.co.innbucks.online.banking.service.attachment.SniffingDigestStream;
import zw.co.innbucks.online.banking.service.storage.StorageBackend;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
@Service
@Transactional
public class AttachmentServiceImpl extends AbstractJpaCrudService<Attachment> implements AttachmentService {

	private static final long INDIVIDUAL_QUOTA = AttachmentConstants.INDIVIDUAL_QUOTA_BYTES;
	private static final long CORPORATE_QUOTA  = AttachmentConstants.CORPORATE_QUOTA_BYTES;

	private final AttachmentRepository              repository;
	private final TransactionRepository             transactionRepository;
	private final AttachmentUploadSessionRepository sessionRepository;
	private final ParticipantService                participantService;
	private final StorageBackend                    storageBackend;
	private final AttachmentAccessLogger            accessLogger;
	private final Path                              uploadRoot;

	public AttachmentServiceImpl(AttachmentRepository repository,
	                             TransactionRepository transactionRepository,
	                             AttachmentUploadSessionRepository sessionRepository,
	                             ParticipantService participantService,
	                             StorageBackend storageBackend,
	                             AttachmentAccessLogger accessLogger,
	                             AttachmentsConfig attachmentsConfig) {
		this.repository        = repository;
		this.transactionRepository = transactionRepository;
		this.sessionRepository = sessionRepository;
		this.participantService = participantService;
		this.storageBackend    = storageBackend;
		this.accessLogger      = accessLogger;
		this.uploadRoot        = Paths.get(attachmentsConfig.getUpload().getRoot());
	}

	@Override
	public JpaCrudRepository<Attachment> getRepository() {
		return repository;
	}

	// ─── Session lifecycle ───────────────────────────────────────────────

	@Override
	@SneakyThrows
	public AttachmentSessionResponse createSession(AttachmentSessionRequest req, UploadedRole role) {

		String participantId = WebUtil.getParticipantId();
		String userId        = WebUtil.getUserId();

		if (!StringUtils.hasText(participantId) || !StringUtils.hasText(userId)) {
			throw new ValidationException("No authenticated user");
		}

		// Client sessions must start ownerless — binding happens server-side inside the owning
		// feature's transaction (e.g. invoice initiate), which is the layer that verifies the
		// caller owns the target record. A caller-supplied ownerId here would let a client
		// attach files to another participant's records.
		if (role == UploadedRole.CLIENT && StringUtils.hasText(req.getOwnerId())) {
			throw new ValidationException("Owner binding is not permitted at upload time");
		}

		CategoryPolicy policy = AttachmentPolicies.find(req.getOwnerType(), req.getCategory())
				.orElseThrow(() -> new ValidationException(
						"No attachment policy for " + req.getOwnerType() + " / " + req.getCategory()));

		// The category comes from the REQUEST BODY, so it is the caller's choice — the endpoint being a
		// client one does not stop them naming a back-office category. Refuse here or the bank's own
		// evidence (a SWIFT settlement proof) becomes something a client can manufacture.
		if (!policy.permitsUploadBy(role)) {
			throw new ValidationException(
					String.format("%s documents cannot be uploaded here", req.getCategory()));
		}

		validateSizeAgainstPolicy(req.getTotalSizeBytes(), policy);
		validateMimeAgainstPolicy(req.getDeclaredContentType(), policy);
		if (StringUtils.hasText(req.getOwnerId())) {
			requireOwnedBy(role, req.getOwnerType(), req.getOwnerId(), participantId);
			validateOwnerCount(req.getOwnerType(), req.getOwnerId(), policy);
		}
		validateParticipantQuota(participantId, req.getTotalSizeBytes());

		int totalChunks = (int) Math.ceil(req.getTotalSizeBytes() / (double) AttachmentConstants.CHUNK_SIZE_BYTES);
		if (totalChunks <= 0) {
			totalChunks = 1;
		}

		AttachmentUploadSession session = AttachmentUploadSession.builder()
				.expiresAt(LocalDateTime.now().plus(AttachmentConstants.SESSION_TTL))
				.participantId(participantId)
				.initiatedBy(userId)
				.ownerType(req.getOwnerType())
				.ownerId(req.getOwnerId())
				.category(req.getCategory())
				.documentType(req.getDocumentType())
				.originalFileName(req.getOriginalFileName())
				.declaredContentType(req.getDeclaredContentType())
				.totalSizeBytes(req.getTotalSizeBytes())
				.totalChunks(totalChunks)
				.tempDir("")  // set after id is generated
				.uploadedRole(role)
				.status(UploadSessionStatus.OPEN)
				.build();

		session = sessionRepository.saveAndFlush(session);

		Path sessionDir = uploadRoot.resolve(session.getId());
		Files.createDirectories(sessionDir);
		session.setTempDir(sessionDir.toAbsolutePath().toString());
		sessionRepository.saveAndFlush(session);

		return AttachmentSessionResponse.builder()
				.sessionId(session.getId())
				.chunkSize(AttachmentConstants.CHUNK_SIZE_BYTES)
				.totalChunks(totalChunks)
				.expiresAt(session.getExpiresAt())
				.build();
	}

	@Override
	@SneakyThrows
	public AttachmentSessionStatusDto getSessionStatus(String sessionId) {

		AttachmentUploadSession session = loadOwnedSession(sessionId);

		List<Integer> received = listReceivedChunks(Paths.get(session.getTempDir()));

		return AttachmentSessionStatusDto.builder()
				.sessionId(session.getId())
				.receivedChunks(received)
				.totalChunks(session.getTotalChunks())
				.expiresAt(session.getExpiresAt())
				.status(session.getStatus())
				.build();
	}

	@Override
	@SneakyThrows
	public void writeChunk(String sessionId, int chunkNumber, InputStream content, long contentLength) {

		AttachmentUploadSession session = loadOwnedSession(sessionId);

		if (session.getStatus() != UploadSessionStatus.OPEN) {
			throw new ValidationException("Upload session is no longer accepting chunks");
		}
		if (chunkNumber < 0 || chunkNumber >= session.getTotalChunks()) {
			throw new ValidationException("Chunk number " + chunkNumber + " is outside session range");
		}

		Path target = Paths.get(session.getTempDir()).resolve(Integer.toString(chunkNumber));
		Path tmp    = Paths.get(session.getTempDir()).resolve(chunkNumber + ".tmp");

		try (OutputStream out = Files.newOutputStream(tmp)) {
			content.transferTo(out);
			out.flush();
		}
		Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
				java.nio.file.StandardCopyOption.ATOMIC_MOVE);

		if (chunkNumber == 0) {
			byte[] header = readHeader(target);
			MagicByteSniffer.sniff(header)
					.filter(t -> matchesDeclared(t, session.getDeclaredContentType()))
					.orElseThrow(() -> {
						abortSession(session, "First-chunk magic-byte mismatch");
						return new ValidationException(
								"File content does not match the declared type");
					});
		}
	}

	@Override
	public AttachmentCompleteResponse completeSession(String sessionId) {
		return completeSession(sessionId, null, null, null);
	}

	@Override
	public AttachmentCompleteResponse completeSession(String sessionId, OwnerType ownerType, String ownerId) {
		return completeSession(sessionId, ownerType, ownerId, null);
	}

	@Override
	@SneakyThrows
	public AttachmentCompleteResponse completeSession(String sessionId, OwnerType ownerType, String ownerId,
			String ownerParticipantId) {

		AttachmentUploadSession session = loadOwnedSession(sessionId);

		if (session.getStatus() != UploadSessionStatus.OPEN) {
			throw new ValidationException("Upload session is not open");
		}

		if (session.getOwnerType() != null && ownerType != null && session.getOwnerType() != ownerType) {
			throw new ValidationException("Cannot rebind session to a different owner type");
		}
		OwnerType effectiveOwnerType = ownerType != null ? ownerType : session.getOwnerType();
		String    effectiveOwnerId   = StringUtils.hasText(ownerId) ? ownerId : session.getOwnerId();
		if (effectiveOwnerType == null || !StringUtils.hasText(effectiveOwnerId)) {
			throw new ValidationException("Upload session has no owner — finalise via the owning service");
		}

		// The owner is usually bound HERE, not at create: the transfer wizard uploads its supporting
		// documents before the transaction exists. So this is the point the client-supplied id actually
		// lands, and it needs the same ownership check. Checked against the SESSION's participant, not the
		// caller's — a back-office completion legitimately runs on the client's behalf.
		requireOwnedBy(session.getUploadedRole(), effectiveOwnerType, effectiveOwnerId,
				session.getParticipantId());

		Path sessionDir = Paths.get(session.getTempDir());
		List<Integer> received = listReceivedChunks(sessionDir);
		if (received.size() != session.getTotalChunks()) {
			throw new ValidationException("Missing chunks — expected " + session.getTotalChunks()
					+ ", received " + received.size());
		}

		session.setStatus(UploadSessionStatus.COMPLETING);
		sessionRepository.saveAndFlush(session);

		CategoryPolicy policy = AttachmentPolicies.find(effectiveOwnerType, session.getCategory())
				.orElseThrow(() -> new ValidationException(
						"No attachment policy for " + effectiveOwnerType + " / " + session.getCategory()));

		// Re-check quota at completion in case other uploads landed in the meantime.
		validateParticipantQuota(session.getParticipantId(), session.getTotalSizeBytes());

		String attachmentId = java.util.UUID.randomUUID().toString();
		MessageDigest digest = MessageDigest.getInstance("SHA-256");
		String detectedType;
		long sizeBytes;
		String storageUri;

		try (AssembledChunkStream assembled = new AssembledChunkStream(sessionDir, session.getTotalChunks());
		     SniffingDigestStream wrapped = new SniffingDigestStream(assembled, digest)) {

			storageUri = storageBackend.put(wrapped, session.getTotalSizeBytes(), attachmentId,
					session.getDeclaredContentType());
			sizeBytes = wrapped.bytesRead();
			detectedType = MagicByteSniffer.sniff(wrapped.header())
					.orElseThrow(() -> new ValidationException(
							"File content does not match an allowed type"));
		}

		if (!matchesDeclared(detectedType, session.getDeclaredContentType())) {
			storageBackend.delete(storageUri);
			abortSession(session, "Magic-byte mismatch on assembled file");
			throw new ValidationException("File content does not match the declared type");
		}
		if (!policy.getAllowedMimeTypes().contains(detectedType)) {
			storageBackend.delete(storageUri);
			abortSession(session, "Detected type not allowed by policy");
			throw new ValidationException("File type is not allowed for this upload");
		}
		if (sizeBytes > policy.getMaxSizeBytes()) {
			storageBackend.delete(storageUri);
			abortSession(session, "Final size exceeds per-file cap");
			throw new ValidationException("File exceeds the maximum allowed size");
		}

		String sha256 = HexFormat.of().formatHex(digest.digest());

		ScanStatus initialScanStatus = switch (storageBackend.kind()) {
			case FILESYSTEM -> ScanStatus.CLEAN;
			case S3, AZURE_BLOB -> ScanStatus.PENDING;
		};

		Attachment attachment = Attachment.builder()
				// Normally the uploader's participant owns the file; an explicit ownerParticipantId
				// re-homes it to the owning client (back-office SWIFT proof shared with the client).
				.participantId(StringUtils.hasText(ownerParticipantId) ? ownerParticipantId : session.getParticipantId())
				.ownerType(effectiveOwnerType)
				.ownerId(effectiveOwnerId)
				.category(session.getCategory())
				.documentType(session.getDocumentType())
				.sha256(sha256)
				.sizeBytes(sizeBytes)
				.contentType(detectedType)
				.storageUri(storageUri)
				.storageKind(storageBackend.kind())
				.scanStatus(initialScanStatus)
				.originalFileName(session.getOriginalFileName())
				.uploadedBy(session.getInitiatedBy())
				.uploadedByName(WebUtil.getUserFullName())
				.uploadedRole(session.getUploadedRole())
				.build();
		attachment.setId(attachmentId);
		attachment = repository.saveAndFlush(attachment);

		session.setStatus(UploadSessionStatus.COMPLETED);
		sessionRepository.saveAndFlush(session);
		deleteRecursively(sessionDir);

		accessLogger.log(attachment, AttachmentAccessLogger.Kind.UPLOAD);

		return AttachmentCompleteResponse.builder()
				.attachmentId(attachment.getId())
				.sha256(sha256)
				.build();
	}

	@Override
	@SneakyThrows
	public void cancelSession(String sessionId) {

		AttachmentUploadSession session = loadOwnedSession(sessionId);

		if (session.getStatus() == UploadSessionStatus.COMPLETED) {
			throw new ValidationException("Cannot cancel a completed session");
		}
		abortSession(session, "Cancelled by client");
	}

	// ─── Read / delete ───────────────────────────────────────────────────

	@Override
	public List<AttachmentDto> listFor(OwnerType ownerType, String ownerId, java.util.Optional<String> participantId) {

		return repository.findAllByOwnerTypeAndOwnerIdOrderByCreatedAsc(ownerType, ownerId).stream()
				.filter(a -> participantId.isEmpty() || a.getParticipantId().equals(participantId.get()))
				.map(this::toDto)
				.collect(Collectors.toList());
	}

	@Override
	@SneakyThrows
	public Attachment getForDownload(String attachmentId, java.util.Optional<String> participantId) {

		Attachment a = repository.findById(attachmentId)
				.orElseThrow(() -> new ResourceNotFoundException("Attachment not found"));

		if (participantId.isPresent() && !a.getParticipantId().equals(participantId.get())) {
			throw new ValidationException("You do not have access to this attachment");
		}
		if (a.getScanStatus() != ScanStatus.CLEAN) {
			throw new ValidationException("Attachment is not yet available for download");
		}
		return a;
	}

	@Override
	public InputStream openStream(Attachment attachment) {
		return storageBackend.open(attachment.getStorageUri());
	}

	@Override
	@SneakyThrows
	public void softDelete(String attachmentId, UploadedRole actor) {

		Attachment a = repository.findById(attachmentId)
				.orElseThrow(() -> new ResourceNotFoundException("Attachment not found"));

		if (UploadedRole.CLIENT == actor) {
			String participantId = WebUtil.getParticipantId();
			if (!a.getParticipantId().equals(participantId)) {
				throw new ValidationException("You do not have access to this attachment");
			}

			// The participant check alone is NOT enough. A back-office upload is deliberately stamped with
			// the CLIENT's participant so the client can see and download it — the SWIFT settlement proof
			// is exactly that — so the check above PASSES for them. Without this the client could delete
			// the bank's own evidence, and @Where(deleted is null) would hide it from back office too.
			if (UploadedRole.BACK_OFFICE == a.getUploadedRole()) {
				throw new ValidationException("This document was provided by the bank and cannot be removed");
			}
		}
		// BACK_OFFICE deliberately skips the participant check: a back-office user's own participant is the
		// back-office one and never matches the client's, so applying it here refused every delete. Their
		// access is scoped by feature permission on the endpoint instead.

		a.setDeleted(LocalDateTime.now());
		repository.saveAndFlush(a);
		accessLogger.log(a, AttachmentAccessLogger.Kind.SOFT_DELETE);
	}

	// ─── Internal helpers ────────────────────────────────────────────────

	/**
	 * Refuses a CLIENT binding an upload to a resource that is not theirs.
	 * <p>
	 * The owner is named in the request and was never checked. The row it creates carries the UPLOADER's
	 * participant, so the victim never sees it and no document leaks — but back office lists a transaction's
	 * attachments UNFILTERED, so a planted file would appear in their review of someone else's transfer.
	 * Worse, {@code validateOwnerCount} counts per owner regardless of participant, so a third party could
	 * fill a category's cap and block the real upload — including back office's own SWIFT settlement proof,
	 * which would leave a wire unable to be confirmed.
	 * <p>
	 * BACK_OFFICE is exempt: it legitimately attaches to any client's resource, and is gated by feature
	 * permission on the endpoint instead. TRANSACTION is the only owner type with a live path today.
	 */
	@SneakyThrows
	private void requireOwnedBy(UploadedRole role, OwnerType ownerType, String ownerId, String participantId) {

		if (UploadedRole.CLIENT != role || OwnerType.TRANSACTION != ownerType) {
			return;
		}

		if (transactionRepository.findFirstByIdAndClientId(ownerId, participantId).isEmpty()) {
			throw new ValidationException("You do not have access to this transaction");
		}
	}

	@SneakyThrows
	private AttachmentUploadSession loadOwnedSession(String sessionId) {
		AttachmentUploadSession session = sessionRepository.findById(sessionId)
				.orElse(null);
		if (session == null) {
			throw new ValidationException("Upload session not found");
		}
		String participantId = WebUtil.getParticipantId();
		if (!session.getParticipantId().equals(participantId)) {
			throw new ValidationException("Upload session does not belong to this participant");
		}
		if (session.getExpiresAt().isBefore(LocalDateTime.now())
				&& session.getStatus() == UploadSessionStatus.OPEN) {
			session.setStatus(UploadSessionStatus.EXPIRED);
			sessionRepository.saveAndFlush(session);
			throw new ValidationException("Upload session has expired");
		}
		return session;
	}

	@SneakyThrows
	private void validateSizeAgainstPolicy(long size, CategoryPolicy policy) {
		if (size > policy.getMaxSizeBytes()) {
			throw new ValidationException("File exceeds the maximum allowed size of "
					+ policy.getMaxSizeBytes() + " bytes");
		}
	}

	@SneakyThrows
	private void validateMimeAgainstPolicy(String declared, CategoryPolicy policy) {
		if (!policy.getAllowedMimeTypes().contains(declared)) {
			throw new ValidationException("File type " + declared + " is not allowed for this upload");
		}
	}

	@SneakyThrows
	private void validateOwnerCount(OwnerType ownerType, String ownerId, CategoryPolicy policy) {
		long current = repository.countByOwnerTypeAndOwnerIdAndCategory(ownerType, ownerId, policy.getCategory());
		if (current >= policy.getMaxCount()) {
			throw new ValidationException("Maximum attachments for this owner already reached");
		}
	}

	@SneakyThrows
	private void validateParticipantQuota(String participantId, long incomingBytes) {
		long current = repository.sumSizeBytesByParticipantId(participantId);
		long cap     = quotaFor(participantId);
		if (current + incomingBytes > cap) {
			throw new ValidationException(
					"This upload would exceed the participant attachment quota of " + cap + " bytes");
		}
	}

	@SneakyThrows
	private long quotaFor(String participantId) {
		Participant p = participantService.findByIdAndValidate(participantId);
		return p.getParticipantType() == ParticipantType.CORPORATE ? CORPORATE_QUOTA : INDIVIDUAL_QUOTA;
	}

	private boolean matchesDeclared(String detected, String declared) {
		return detected.equalsIgnoreCase(declared);
	}

	@SneakyThrows
	private byte[] readHeader(Path file) {
		byte[] header = new byte[AttachmentConstants.SNIFF_BYTES];
		try (InputStream in = Files.newInputStream(file)) {
			int read = in.read(header);
			if (read < 4) {
				return new byte[0];
			}
			if (read < header.length) {
				byte[] trimmed = new byte[read];
				System.arraycopy(header, 0, trimmed, 0, read);
				return trimmed;
			}
		}
		return header;
	}

	@SneakyThrows
	private List<Integer> listReceivedChunks(Path dir) {
		List<Integer> received = new ArrayList<>();
		if (!Files.isDirectory(dir)) {
			return received;
		}
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
			for (Path p : stream) {
				String name = p.getFileName().toString();
				if (name.endsWith(".tmp")) {
					continue;
				}
				try {
					received.add(Integer.parseInt(name));
				} catch (NumberFormatException ignored) {
				}
			}
		}
		received.sort(Comparator.naturalOrder());
		return received;
	}

	@SneakyThrows
	private void abortSession(AttachmentUploadSession session, String reason) {
		session.setStatus(UploadSessionStatus.ABORTED);
		sessionRepository.saveAndFlush(session);
		deleteRecursively(Paths.get(session.getTempDir()));
		log.info("Aborted upload session {} — {}", session.getId(), reason);
	}

	@SneakyThrows
	private void deleteRecursively(Path dir) {
		if (!Files.exists(dir)) {
			return;
		}
		try (Stream<Path> walk = Files.walk(dir)) {
			walk.sorted(Comparator.reverseOrder()).forEach(p -> {
				try {
					Files.deleteIfExists(p);
				} catch (IOException e) {
					log.warn("Failed to delete {}: {}", p, e.getMessage());
				}
			});
		}
	}

	private AttachmentDto toDto(Attachment a) {
		return AttachmentDto.builder()
				.id(a.getId())
				.ownerType(a.getOwnerType())
				.ownerId(a.getOwnerId())
				.category(a.getCategory())
				.documentType(a.getDocumentType())
				.originalFileName(a.getOriginalFileName())
				.sizeBytes(a.getSizeBytes())
				.contentType(a.getContentType())
				.scanStatus(a.getScanStatus())
				.uploadedRole(a.getUploadedRole())
				.uploadedByName(a.getUploadedByName())
				.created(a.getCreated())
				.build();
	}

}
