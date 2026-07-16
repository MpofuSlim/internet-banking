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
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.online.banking.domain.enums.AttachmentCategory;
import zw.co.innbucks.online.banking.domain.enums.OwnerType;
import zw.co.innbucks.online.banking.domain.enums.ScanStatus;
import zw.co.innbucks.online.banking.domain.enums.StorageKind;
import zw.co.innbucks.online.banking.domain.enums.TelegraphicTransferDocumentType;
import zw.co.innbucks.online.banking.domain.enums.UploadedRole;

@Data
@Entity
@SuperBuilder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "attachments",
		indexes = {
				@Index(name = "idx_attach_owner", columnList = "ownerType, ownerId"),
				@Index(name = "idx_attach_participant", columnList = "participantId"),
				@Index(name = "idx_attach_category", columnList = "category"),
				@Index(name = "idx_attach_scan_status", columnList = "scanStatus"),
				@Index(name = "idx_attach_deleted", columnList = "deleted")
		})
@Where(clause = "deleted is null")
public class Attachment extends AbstractEntity {

	@Column(nullable = false)
	private String           participantId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 50)
	private OwnerType        ownerType;

	@Column(nullable = false)
	private String           ownerId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 50)
	private AttachmentCategory category;

	// What the client says this document is. Nullable — only TT supporting documents carry a type, and
	// even there it is optional. Kept separate from `category`, which drives the upload policy and the
	// back-office authorization gate (see TelegraphicTransferDocumentType).
	@Enumerated(EnumType.STRING)
	@Column(length = 50)
	private TelegraphicTransferDocumentType documentType;

	@Column(nullable = false, length = 64)
	private String           sha256;

	@Column(nullable = false)
	private long             sizeBytes;

	@Column(nullable = false, length = 100)
	private String           contentType;

	@Column(nullable = false, length = 500)
	private String           storageUri;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 30)
	private StorageKind      storageKind;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 30)
	private ScanStatus       scanStatus;

	@Column(nullable = false)
	private String           originalFileName;

	@Column(nullable = false)
	private String           uploadedBy;

	@Column(nullable = false)
	private String           uploadedByName;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 50)
	private UploadedRole     uploadedRole;
}
