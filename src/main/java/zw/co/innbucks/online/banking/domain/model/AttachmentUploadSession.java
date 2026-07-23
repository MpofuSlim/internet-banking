package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.online.banking.domain.enums.AttachmentCategory;
import zw.co.innbucks.online.banking.domain.enums.OwnerType;
import zw.co.innbucks.online.banking.domain.enums.TelegraphicTransferDocumentType;
import zw.co.innbucks.online.banking.domain.enums.UploadSessionStatus;

import java.time.LocalDateTime;

@Data
@Entity
@SuperBuilder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "attachment_upload_sessions",
		indexes = {
				@Index(name = "idx_upload_session_participant", columnList = "participantId"),
				@Index(name = "idx_upload_session_expires", columnList = "expiresAt"),
				@Index(name = "idx_upload_session_status", columnList = "status")
		})
public class AttachmentUploadSession extends AbstractEntity {

	@Column(nullable = false)
	private LocalDateTime    expiresAt;

	@Column(nullable = false)
	private String           participantId;

	@Column(nullable = false)
	private String           initiatedBy;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 50)
	private OwnerType        ownerType;

	private String           ownerId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 50)
	private AttachmentCategory category;

	// Carried through the chunked upload so complete() can stamp it on the Attachment. Nullable.
	@Enumerated(EnumType.STRING)
	@Column(length = 50)
	private TelegraphicTransferDocumentType documentType;

	@Column(nullable = false)
	private String           originalFileName;

	@Column(nullable = false, length = 100)
	private String           declaredContentType;

	@Column(nullable = false)
	private long             totalSizeBytes;

	@Column(nullable = false)
	private int              totalChunks;

	@Column(nullable = false, length = 500)
	private String           tempDir;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 50)
	private zw.co.innbucks.online.banking.domain.enums.UploadedRole uploadedRole;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 30)
	private UploadSessionStatus status;
}
