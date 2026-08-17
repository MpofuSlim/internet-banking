package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import zw.co.innbucks.core.exception.ResourceNotFoundException;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.AttachmentCompleteResponse;
import zw.co.innbucks.online.banking.domain.dto.AttachmentSessionRequest;
import zw.co.innbucks.online.banking.domain.dto.AttachmentSessionResponse;
import zw.co.innbucks.online.banking.domain.dto.AttachmentSessionStatusDto;
import zw.co.innbucks.online.banking.domain.enums.AttachmentCategory;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.OwnerType;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.enums.ScanStatus;
import zw.co.innbucks.online.banking.domain.enums.StorageKind;
import zw.co.innbucks.online.banking.domain.enums.TelegraphicTransferDocumentType;
import zw.co.innbucks.online.banking.domain.enums.UploadSessionStatus;
import zw.co.innbucks.online.banking.domain.enums.UploadedRole;
import zw.co.innbucks.online.banking.domain.model.Attachment;
import zw.co.innbucks.online.banking.domain.model.AttachmentUploadSession;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.repository.AttachmentRepository;
import zw.co.innbucks.online.banking.repository.TransactionRepository;
import zw.co.innbucks.online.banking.repository.AttachmentUploadSessionRepository;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.attachment.AttachmentAccessLogger;
import zw.co.innbucks.online.banking.service.attachment.AttachmentConstants;
import zw.co.innbucks.online.banking.service.storage.StorageBackend;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AttachmentServiceImplTest {

	@TempDir
	Path uploadRoot;

	AttachmentRepository              attachmentRepo;
	TransactionRepository             transactionRepo;
	AttachmentUploadSessionRepository sessionRepo;
	ParticipantService                participantService;
	StorageBackend                    storageBackend;
	AttachmentAccessLogger            accessLogger;
	AttachmentServiceImpl             service;

	private static final String OWNER_ID  = "owner-1";

	@BeforeEach
	void setUp() {
		attachmentRepo     = mock(AttachmentRepository.class);
		transactionRepo    = mock(TransactionRepository.class);
		sessionRepo        = mock(AttachmentUploadSessionRepository.class);
		participantService = mock(ParticipantService.class);
		storageBackend     = mock(StorageBackend.class);
		accessLogger       = mock(AttachmentAccessLogger.class);

		zw.co.innbucks.online.banking.config.AttachmentsConfig cfg =
				new zw.co.innbucks.online.banking.config.AttachmentsConfig();
		cfg.getUpload().setRoot(uploadRoot.toString());
		service = new AttachmentServiceImpl(attachmentRepo, transactionRepo, sessionRepo, participantService,
				storageBackend, accessLogger, cfg);

		MockSecurityContext.setDefaultUser();

		// Default storage kind = FILESYSTEM (so completed attachments are CLEAN immediately).
		when(storageBackend.kind()).thenReturn(StorageKind.FILESYSTEM);
		// saveAndFlush — assign id if missing.
		when(sessionRepo.saveAndFlush(any(AttachmentUploadSession.class)))
				.thenAnswer(TestFixtures.assignIdOnSave("session-id"));
		// Default: the client owns the transaction they are attaching to, which is the case in every flow
		// except the one the ownership guard exists to refuse — that test overrides this for its own id.
		when(transactionRepo.findFirstByIdAndClientId(anyString(), anyString()))
				.thenReturn(Optional.of(new Transaction()));
		when(attachmentRepo.saveAndFlush(any(Attachment.class)))
				.thenAnswer(invocation -> invocation.getArgument(0));
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	// ─── createSession ───────────────────────────────────────────────────

	@Nested
	class CreateSession {

		@Test
		void acceptsValidRequest() throws Exception {

			when(participantService.findByIdAndValidate(anyString()))
					.thenReturn(corporateParticipant());

			AttachmentSessionResponse response = service.createSession(
					sessionRequest("invoice.pdf", "application/pdf", 1_000_000L,
							OwnerType.INVOICE, AttachmentCategory.INVOICE),
					UploadedRole.CLIENT);

			assertThat(response.getSessionId()).isEqualTo("session-id");
			assertThat(response.getChunkSize()).isEqualTo(AttachmentConstants.CHUNK_SIZE_BYTES);
			assertThat(response.getTotalChunks()).isEqualTo(1);
			assertThat(Files.isDirectory(uploadRoot.resolve("session-id"))).isTrue();
		}

		@Test
		void clientCannotBindAnUploadToAnotherClientsTransaction() {

			// A planted owner id would surface the file in back office's UNFILTERED attachment list for
			// someone else's transfer, and could fill the per-owner count cap to block the real upload.
			// Client sessions are refused ANY owner binding at upload time — binding happens server-side
			// inside the owning feature's transaction, which verifies ownership (requireOwnedBy remains a
			// second layer should that blanket rule ever narrow). Every live client flow uploads ownerless.
			AttachmentSessionRequest req = sessionRequest("doc.pdf", "application/pdf",
					100L, OwnerType.TRANSACTION, AttachmentCategory.TELEGRAPHIC_TRANSFER_SUPPORTING);
			req.setOwnerId("someone-elses-tx");

			assertThatThrownBy(() -> service.createSession(req, UploadedRole.CLIENT))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Owner binding is not permitted at upload time");
		}

		@Test
		void clientCannotUploadTheBankOnlySwiftProof() {

			// The category is chosen in the REQUEST BODY, so hitting a client endpoint does not stop a
			// client naming a back-office category. Without the role check on the policy, a client could
			// post their own "SWIFT settlement proof" and it would render back as a bank document.
			AttachmentSessionRequest req = sessionRequest("fake-swift.pdf", "application/pdf",
					100L, OwnerType.TRANSACTION, AttachmentCategory.TELEGRAPHIC_TRANSFER_SWIFT);

			assertThatThrownBy(() -> service.createSession(req, UploadedRole.CLIENT))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("cannot be uploaded here");
		}

		@Test
		void backOfficeCanUploadTheSwiftProof() throws Exception {

			when(participantService.findByIdAndValidate(anyString()))
					.thenReturn(corporateParticipant());

			AttachmentSessionRequest req = sessionRequest("mt103.pdf", "application/pdf",
					100L, OwnerType.TRANSACTION, AttachmentCategory.TELEGRAPHIC_TRANSFER_SWIFT);

			assertThat(service.createSession(req, UploadedRole.BACK_OFFICE)).isNotNull();
		}

		@Test
		void rejectsOversizeFile() throws Exception {

			when(participantService.findByIdAndValidate(anyString()))
					.thenReturn(corporateParticipant());

			AttachmentSessionRequest req = sessionRequest("big.pdf", "application/pdf",
					60L * 1024 * 1024, OwnerType.INVOICE, AttachmentCategory.INVOICE);

			assertThatThrownBy(() -> service.createSession(req, UploadedRole.CLIENT))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("maximum allowed size");
		}

		@Test
		void rejectsBadDeclaredMime() throws Exception {

			when(participantService.findByIdAndValidate(anyString()))
					.thenReturn(corporateParticipant());

			AttachmentSessionRequest req = sessionRequest("bad.exe", "application/octet-stream",
					100L, OwnerType.INVOICE, AttachmentCategory.INVOICE);

			assertThatThrownBy(() -> service.createSession(req, UploadedRole.CLIENT))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("not allowed");
		}

		@Test
		void rejectsWhenOwnerCountCapReached() throws Exception {

			when(participantService.findByIdAndValidate(anyString()))
					.thenReturn(corporateParticipant());
			when(attachmentRepo.countByOwnerTypeAndOwnerIdAndCategory(
					eq(OwnerType.INVOICE), eq(OWNER_ID), eq(AttachmentCategory.INVOICE)))
					.thenReturn(5L); // at INVOICE policy maxCount (5) — next upload must be rejected

			// owner-bound creation is a back-office path; client sessions open ownerless
			AttachmentSessionRequest req = sessionRequest("dup.pdf", "application/pdf",
					100L, OwnerType.INVOICE, AttachmentCategory.INVOICE);
			req.setOwnerId(OWNER_ID);

			assertThatThrownBy(() -> service.createSession(req, UploadedRole.BACK_OFFICE))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Maximum attachments");
		}

		@Test
		void rejectsClientSuppliedOwnerId() throws Exception {

			AttachmentSessionRequest req = sessionRequest("invoice.pdf", "application/pdf",
					100L, OwnerType.INVOICE, AttachmentCategory.INVOICE);
			req.setOwnerId("someone-elses-invoice-id");

			assertThatThrownBy(() -> service.createSession(req, UploadedRole.CLIENT))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Owner binding is not permitted");
		}

		@Test
		void rejectsWhenParticipantQuotaExceeded() throws Exception {

			when(participantService.findByIdAndValidate(anyString()))
					.thenReturn(individualParticipant());
			// Individual quota = 50 MB; pretend they've used 49 MB already.
			when(attachmentRepo.sumSizeBytesByParticipantId(anyString()))
					.thenReturn(49L * 1024 * 1024);

			AttachmentSessionRequest req = sessionRequest("big.pdf", "application/pdf",
					5L * 1024 * 1024, OwnerType.INVOICE, AttachmentCategory.INVOICE);

			assertThatThrownBy(() -> service.createSession(req, UploadedRole.CLIENT))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("quota");
		}
	}

	// ─── writeChunk ──────────────────────────────────────────────────────

	@Nested
	class WriteChunk {

		@Test
		void writesChunkToDisk() throws Exception {

			AttachmentUploadSession session = openSession(2);
			byte[] payload = pdfHeader();

			service.writeChunk(session.getId(), 0, new ByteArrayInputStream(payload), payload.length);

			Path chunk = uploadRoot.resolve(session.getId()).resolve("0");
			assertThat(Files.exists(chunk)).isTrue();
			assertThat(Files.readAllBytes(chunk)).isEqualTo(payload);
		}

		@Test
		void rejectsChunkBeyondTotal() throws Exception {

			AttachmentUploadSession session = openSession(2);

			assertThatThrownBy(() -> service.writeChunk(
					session.getId(), 5, new ByteArrayInputStream(new byte[1]), 1))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("outside session range");
		}

		@Test
		void firstChunkMustMatchDeclaredType() throws Exception {

			AttachmentUploadSession session = openSession(2);
			byte[] notPdf = new byte[] { 'M', 'Z', 0x00, 0x01, 0x02, 0x03 };

			assertThatThrownBy(() -> service.writeChunk(
					session.getId(), 0, new ByteArrayInputStream(notPdf), notPdf.length))
					.isInstanceOf(ValidationException.class);

			// Session aborted → temp_dir purged.
			assertThat(Files.exists(uploadRoot.resolve(session.getId()))).isFalse();
		}
	}

	// ─── completeSession ─────────────────────────────────────────────────

	@Nested
	class CompleteSession {

		@Test
		void assemblesHashesAndPersistsAttachment() throws Exception {

			AttachmentUploadSession session = openSession(1);
			byte[] payload = pdfHeader();
			Files.write(uploadRoot.resolve(session.getId()).resolve("0"), payload);
			session.setTotalSizeBytes(payload.length);
			session.setTotalChunks(1);

			when(participantService.findByIdAndValidate(anyString()))
					.thenReturn(corporateParticipant());
			// Drain the InputStream the way a real backend would, so SniffingDigestStream
			// fills its header buffer and computes the hash.
			when(storageBackend.put(any(InputStream.class), org.mockito.ArgumentMatchers.anyLong(),
					anyString(), anyString())).thenAnswer(invocation -> {
				java.io.InputStream in = invocation.getArgument(0);
				in.transferTo(java.io.OutputStream.nullOutputStream());
				return "file:///fake/uri";
			});

			AttachmentCompleteResponse response = service.completeSession(session.getId());

			assertThat(response.getAttachmentId()).isNotBlank();
			assertThat(response.getSha256()).hasSize(64);

			ArgumentCaptor<Attachment> captor = ArgumentCaptor.forClass(Attachment.class);
			verify(attachmentRepo).saveAndFlush(captor.capture());
			Attachment saved = captor.getValue();
			assertThat(saved.getContentType()).isEqualTo("application/pdf");
			assertThat(saved.getScanStatus()).isEqualTo(ScanStatus.CLEAN);
			assertThat(saved.getStorageKind()).isEqualTo(StorageKind.FILESYSTEM);
			assertThat(saved.getOwnerType()).isEqualTo(session.getOwnerType());

			// Session marked COMPLETED and temp dir purged.
			assertThat(session.getStatus()).isEqualTo(UploadSessionStatus.COMPLETED);
			assertThat(Files.exists(uploadRoot.resolve(session.getId()))).isFalse();
		}

		@Test
		void rejectsWhenChunksMissing() throws Exception {

			AttachmentUploadSession session = openSession(2); // expects 2 chunks but only dir exists, no chunks

			assertThatThrownBy(() -> service.completeSession(session.getId()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Missing chunks");
		}

		@Test
		void carriesTheClientsDocumentTypeThroughToTheAttachment() throws Exception {
			// The label is captured when the session opens and must survive the chunked upload — it is
			// the only thing that tells the reviewer this file is the invoice.
			AttachmentUploadSession session = openSession(1);
			session.setDocumentType(TelegraphicTransferDocumentType.INVOICE);
			stubCompleteSessionStorage(session);

			service.completeSession(session.getId());

			ArgumentCaptor<Attachment> captor = ArgumentCaptor.forClass(Attachment.class);
			verify(attachmentRepo).saveAndFlush(captor.capture());
			Attachment saved = captor.getValue();
			assertThat(saved.getDocumentType()).isEqualTo(TelegraphicTransferDocumentType.INVOICE);
			// The category is what the policy and the back-office access gate key on — an INVOICE label
			// must NOT rewrite it, or International Banking loses access to its own client's document.
			assertThat(saved.getCategory()).isEqualTo(AttachmentCategory.TELEGRAPHIC_TRANSFER_SUPPORTING);
		}

		@Test
		void anUnlabelledDocumentStillCompletes() throws Exception {
			// Labels are optional — "at least one document, of any kind" is the only rule.
			AttachmentUploadSession session = openSession(1);   // no documentType set
			stubCompleteSessionStorage(session);

			service.completeSession(session.getId());

			ArgumentCaptor<Attachment> captor = ArgumentCaptor.forClass(Attachment.class);
			verify(attachmentRepo).saveAndFlush(captor.capture());
			assertThat(captor.getValue().getDocumentType()).isNull();
		}
	}

	// ─── cancelSession ───────────────────────────────────────────────────

	@Nested
	class CancelSession {

		@Test
		void purgesTempDir() throws Exception {

			AttachmentUploadSession session = openSession(1);
			Files.write(uploadRoot.resolve(session.getId()).resolve("0"), pdfHeader());

			service.cancelSession(session.getId());

			assertThat(session.getStatus()).isEqualTo(UploadSessionStatus.ABORTED);
			assertThat(Files.exists(uploadRoot.resolve(session.getId()))).isFalse();
		}
	}

	// ─── getForDownload + softDelete ─────────────────────────────────────

	@Nested
	class DownloadAndDelete {

		@Test
		void getForDownloadReturnsCleanAttachment() {

			Attachment a = newAttachment(ScanStatus.CLEAN);
			when(attachmentRepo.findById(a.getId())).thenReturn(Optional.of(a));

			Attachment fetched = service.getForDownload(a.getId(), Optional.of(TestFixtures.PARTICIPANT_ID));
			assertThat(fetched).isSameAs(a);
		}

		@Test
		void getForDownloadRefusesPendingScan() {

			Attachment a = newAttachment(ScanStatus.PENDING);
			when(attachmentRepo.findById(a.getId())).thenReturn(Optional.of(a));

			assertThatThrownBy(() -> service.getForDownload(a.getId(), Optional.of(TestFixtures.PARTICIPANT_ID)))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("not yet available");
		}

		@Test
		void getForDownloadRefusesOtherParticipant() {

			Attachment a = newAttachment(ScanStatus.CLEAN);
			a.setParticipantId("someone-else");
			when(attachmentRepo.findById(a.getId())).thenReturn(Optional.of(a));

			assertThatThrownBy(() -> service.getForDownload(a.getId(), Optional.of(TestFixtures.PARTICIPANT_ID)))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("do not have access");
		}

		@Test
		void getForDownloadThrowsWhenMissing() {

			when(attachmentRepo.findById(anyString())).thenReturn(Optional.empty());

			assertThatThrownBy(() -> service.getForDownload("missing", Optional.of(TestFixtures.PARTICIPANT_ID)))
					.isInstanceOf(ResourceNotFoundException.class);
		}

		@Test
		void getForDownloadEmptyParticipantSkipsScopingForBackOffice() {

			Attachment a = newAttachment(ScanStatus.CLEAN);
			a.setParticipantId("any-other-participant");
			when(attachmentRepo.findById(a.getId())).thenReturn(Optional.of(a));

			Attachment fetched = service.getForDownload(a.getId(), Optional.empty());

			assertThat(fetched).isSameAs(a);
		}

		@Test
		void softDeleteMarksRowDeleted() {

			Attachment a = newAttachment(ScanStatus.CLEAN);
			when(attachmentRepo.findById(a.getId())).thenReturn(Optional.of(a));

			service.softDelete(a.getId(), UploadedRole.CLIENT);

			ArgumentCaptor<Attachment> captor = ArgumentCaptor.forClass(Attachment.class);
			verify(attachmentRepo).saveAndFlush(captor.capture());
			assertThat(captor.getValue().getDeleted()).isNotNull();
		}

		@Test
		void clientCannotDeleteADocumentTheBankProvided() {

			// A back-office upload is stamped with the CLIENT's participant so the client can download it —
			// the SWIFT settlement proof is exactly that — so the participant check ALONE passes for them.
			// Without the uploadedRole check they could delete the bank's own evidence of the wire, and
			// @Where(deleted is null) would then hide it from back office too.
			Attachment a = newAttachment(ScanStatus.CLEAN);
			a.setUploadedRole(UploadedRole.BACK_OFFICE);
			when(attachmentRepo.findById(a.getId())).thenReturn(Optional.of(a));

			assertThatThrownBy(() -> service.softDelete(a.getId(), UploadedRole.CLIENT))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("provided by the bank");

			verify(attachmentRepo, never()).saveAndFlush(any(Attachment.class));
		}

		@Test
		void backOfficeCanDeleteItsOwnUpload() {

			// The participant check is skipped for BACK_OFFICE deliberately: a back-office user's own
			// participant never matches the client's, so applying it refused every back-office delete.
			Attachment a = newAttachment(ScanStatus.CLEAN);
			a.setUploadedRole(UploadedRole.BACK_OFFICE);
			when(attachmentRepo.findById(a.getId())).thenReturn(Optional.of(a));

			service.softDelete(a.getId(), UploadedRole.BACK_OFFICE);

			verify(attachmentRepo).saveAndFlush(any(Attachment.class));
		}
	}

	// ─── listFor ─────────────────────────────────────────────────────────

	@Nested
	class ListFor {

		@Test
		void clientScopeReturnsOnlyParticipantsRows() {

			Attachment mine    = newAttachment(ScanStatus.CLEAN);
			Attachment another = newAttachment(ScanStatus.CLEAN);
			another.setParticipantId("another-participant");

			when(attachmentRepo.findAllByOwnerTypeAndOwnerIdOrderByCreatedAsc(
					OwnerType.TRANSACTION, OWNER_ID))
					.thenReturn(List.of(mine, another));

			List<?> result = service.listFor(OwnerType.TRANSACTION, OWNER_ID,
					Optional.of(TestFixtures.PARTICIPANT_ID));
			assertThat(result).hasSize(1);
		}

		@Test
		void backOfficeScopeReturnsAllRows() {

			Attachment mine    = newAttachment(ScanStatus.CLEAN);
			Attachment another = newAttachment(ScanStatus.CLEAN);
			another.setParticipantId("another-participant");

			when(attachmentRepo.findAllByOwnerTypeAndOwnerIdOrderByCreatedAsc(
					OwnerType.TRANSACTION, OWNER_ID))
					.thenReturn(List.of(mine, another));

			List<?> result = service.listFor(OwnerType.TRANSACTION, OWNER_ID, Optional.empty());
			assertThat(result).hasSize(2);
		}
	}

	// ─── helpers ─────────────────────────────────────────────────────────

	// Client sessions open ownerless (the F1 flow binds server-side at completion),
	// so the canonical request carries no ownerId.
	private AttachmentSessionRequest sessionRequest(String name, String type, long size,
	                                                OwnerType ownerType, AttachmentCategory category) {
		return AttachmentSessionRequest.builder()
				.ownerType(ownerType)
				.category(category)
				.originalFileName(name)
				.declaredContentType(type)
				.totalSizeBytes(size)
				.build();
	}

	/** Writes a single valid PDF chunk for the session and drains the stream the way a real backend would. */
	private void stubCompleteSessionStorage(AttachmentUploadSession session) throws Exception {
		byte[] payload = pdfHeader();
		Files.write(uploadRoot.resolve(session.getId()).resolve("0"), payload);
		session.setTotalSizeBytes(payload.length);
		session.setTotalChunks(1);

		when(participantService.findByIdAndValidate(anyString())).thenReturn(corporateParticipant());
		when(storageBackend.put(any(InputStream.class), org.mockito.ArgumentMatchers.anyLong(),
				anyString(), anyString())).thenAnswer(invocation -> {
			java.io.InputStream in = invocation.getArgument(0);
			in.transferTo(java.io.OutputStream.nullOutputStream());
			return "file:///fake/uri";
		});
	}

	private AttachmentUploadSession openSession(int totalChunks) throws Exception {

		String sessionId = "sess-" + UUID.randomUUID();
		Path dir = uploadRoot.resolve(sessionId);
		Files.createDirectories(dir);

		AttachmentUploadSession session = AttachmentUploadSession.builder()
				.expiresAt(LocalDateTime.now().plusHours(1))
				.participantId(TestFixtures.PARTICIPANT_ID)
				.initiatedBy(TestFixtures.USER_ID)
				.ownerType(OwnerType.TRANSACTION)
				.ownerId(OWNER_ID)
				.category(AttachmentCategory.TELEGRAPHIC_TRANSFER_SUPPORTING)
				.originalFileName("file.pdf")
				.declaredContentType("application/pdf")
				.totalSizeBytes(1024)
				.totalChunks(totalChunks)
				.tempDir(dir.toAbsolutePath().toString())
				.uploadedRole(UploadedRole.CLIENT)
				.status(UploadSessionStatus.OPEN)
				.build();
		session.setId(sessionId);

		when(sessionRepo.findById(sessionId)).thenReturn(Optional.of(session));
		return session;
	}

	private Attachment newAttachment(ScanStatus status) {
		Attachment a = Attachment.builder()
				.participantId(TestFixtures.PARTICIPANT_ID)
				.ownerType(OwnerType.TRANSACTION)
				.ownerId(OWNER_ID)
				.category(AttachmentCategory.TELEGRAPHIC_TRANSFER_SUPPORTING)
				.sha256("0".repeat(64))
				.sizeBytes(123)
				.contentType("application/pdf")
				.storageUri("file:///x")
				.storageKind(StorageKind.FILESYSTEM)
				.scanStatus(status)
				.originalFileName("doc.pdf")
				.uploadedBy(TestFixtures.USER_ID)
				.uploadedByName("John Smith")
				.uploadedRole(UploadedRole.CLIENT)
				.build();
		a.setId("att-1");
		return a;
	}

	private Participant corporateParticipant() {
		Participant p = TestFixtures.participant(AuthType.SIMPLE);
		p.setParticipantType(ParticipantType.CORPORATE);
		return p;
	}

	private Participant individualParticipant() {
		Participant p = TestFixtures.participant(AuthType.SIMPLE);
		p.setParticipantType(ParticipantType.INDIVIDUAL);
		return p;
	}

	private byte[] pdfHeader() {
		return new byte[] { '%', 'P', 'D', 'F', '-', '1', '.', '4', '\n', 'a', 'b', 'c' };
	}
}
