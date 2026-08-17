package zw.co.innbucks.online.banking.service.attachment;

import zw.co.innbucks.online.banking.domain.enums.AttachmentCategory;
import zw.co.innbucks.online.banking.domain.enums.OwnerType;
import zw.co.innbucks.online.banking.domain.enums.UploadedRole;

import java.util.List;
import java.util.Optional;
import java.util.Set;

public final class AttachmentPolicies {

	private static final Set<String> DEFAULT_MIME_TYPES = Set.of(
			"application/pdf", "image/jpeg", "image/png");

	private static final long MB                = 1024L * 1024L;
	private static final long DEFAULT_FILE_CAP  = 50 * MB;
	private static final long DEFAULT_TOTAL_CAP = 200 * MB;

	public static final CategoryPolicy INVOICE_POLICY = CategoryPolicy.builder()
			.ownerType(OwnerType.INVOICE)
			.category(AttachmentCategory.INVOICE)
			.required(true).minCount(1).maxCount(5)
			.maxSizeBytes(DEFAULT_FILE_CAP)
			.maxTotalSizeBytes(5 * DEFAULT_FILE_CAP)
			.allowedMimeTypes(DEFAULT_MIME_TYPES)
			.build();

	public static final CategoryPolicy TELEGRAPHIC_TRANSFER_SUPPORTING_POLICY = CategoryPolicy.builder()
			.ownerType(OwnerType.TRANSACTION)
			.category(AttachmentCategory.TELEGRAPHIC_TRANSFER_SUPPORTING)
			.required(true).minCount(1).maxCount(10)
			.maxSizeBytes(DEFAULT_FILE_CAP)
			.maxTotalSizeBytes(DEFAULT_TOTAL_CAP)
			.allowedMimeTypes(DEFAULT_MIME_TYPES)
			.build();

	public static final CategoryPolicy TELEGRAPHIC_TRANSFER_RESPONSE_POLICY = CategoryPolicy.builder()
			.ownerType(OwnerType.TRANSACTION)
			.category(AttachmentCategory.TELEGRAPHIC_TRANSFER_RESPONSE)
			.required(false).maxCount(10)
			.maxSizeBytes(DEFAULT_FILE_CAP)
			.maxTotalSizeBytes(DEFAULT_TOTAL_CAP)
			.allowedMimeTypes(DEFAULT_MIME_TYPES)
			.build();

	// Back-office SWIFT/MT103 settlement proof uploaded at confirmation. A wire is settled once, so a
	// small handful of pages at most; the client sees it as the transfer's completion document.
	public static final CategoryPolicy TELEGRAPHIC_TRANSFER_SWIFT_POLICY = CategoryPolicy.builder()
			.ownerType(OwnerType.TRANSACTION)
			.category(AttachmentCategory.TELEGRAPHIC_TRANSFER_SWIFT)
			.required(true).minCount(1).maxCount(5)
			.maxSizeBytes(DEFAULT_FILE_CAP)
			.maxTotalSizeBytes(DEFAULT_TOTAL_CAP)
			.allowedMimeTypes(DEFAULT_MIME_TYPES)
			// BACK_OFFICE only — this is the BANK's evidence that the wire left. The client reads and
			// downloads it but must never be able to post one: the category is picked by the caller in the
			// request body, so without this a client upload would render back as a bank document.
			.allowedUploadedRole(UploadedRole.BACK_OFFICE)
			.build();

	private static final List<CategoryPolicy> ALL = List.of(
			INVOICE_POLICY, TELEGRAPHIC_TRANSFER_SUPPORTING_POLICY, TELEGRAPHIC_TRANSFER_RESPONSE_POLICY,
			TELEGRAPHIC_TRANSFER_SWIFT_POLICY);

	private AttachmentPolicies() {}

	public static Optional<CategoryPolicy> find(OwnerType ownerType, AttachmentCategory category) {
		return ALL.stream()
				.filter(p -> p.getOwnerType() == ownerType && p.getCategory() == category)
				.findFirst();
	}

	public static List<CategoryPolicy> all() {
		return ALL;
	}
}
