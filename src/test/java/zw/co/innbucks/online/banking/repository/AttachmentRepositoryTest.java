package zw.co.innbucks.online.banking.repository;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import zw.co.innbucks.online.banking.domain.enums.AttachmentCategory;
import zw.co.innbucks.online.banking.domain.enums.OwnerType;
import zw.co.innbucks.online.banking.domain.enums.ScanStatus;
import zw.co.innbucks.online.banking.domain.enums.StorageKind;
import zw.co.innbucks.online.banking.domain.enums.UploadedRole;
import zw.co.innbucks.online.banking.domain.model.Attachment;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@ActiveProfiles("test")
// schema.sql is PostgreSQL-only (DO $$ … $$ blocks); skip it under H2. Hibernate's
// ddl-auto=create-drop builds the schema from entities, which is what we want for repo tests.
@TestPropertySource(properties = "spring.sql.init.mode=never")
class AttachmentRepositoryTest {

	@Autowired private TestEntityManager     em;
	@Autowired private AttachmentRepository  repository;

	private Attachment persist(String participantId, OwnerType ownerType, String ownerId,
	                           AttachmentCategory category, long size) {
		Attachment a = Attachment.builder()
				.participantId(participantId)
				.ownerType(ownerType)
				.ownerId(ownerId)
				.category(category)
				.sha256("0".repeat(64))
				.sizeBytes(size)
				.contentType("application/pdf")
				.storageUri("file:///fake/" + ownerId)
				.storageKind(StorageKind.FILESYSTEM)
				.scanStatus(ScanStatus.CLEAN)
				.originalFileName("doc.pdf")
				.uploadedBy("user-1")
				.uploadedByName("Test User")
				.uploadedRole(UploadedRole.CLIENT)
				.build();
		return em.persistFlushFind(a);
	}

	@Nested
	class FindAllByOwner {

		@Test
		void returnsOnlyMatchingOwnerRows() {
			Attachment mine    = persist("p1", OwnerType.INVOICE,     "owner-a", AttachmentCategory.INVOICE, 100);
			persist("p1",                 OwnerType.TRANSACTION, "owner-a", AttachmentCategory.TELEGRAPHIC_TRANSFER_SUPPORTING, 200);
			persist("p1",                 OwnerType.INVOICE,     "owner-b", AttachmentCategory.INVOICE, 300);

			List<Attachment> result = repository.findAllByOwnerTypeAndOwnerIdOrderByCreatedAsc(
					OwnerType.INVOICE, "owner-a");

			assertThat(result).extracting(Attachment::getId).containsExactly(mine.getId());
		}
	}

	@Nested
	class CountAndScope {

		@Test
		void countsByOwnerAndCategory() {
			persist("p1", OwnerType.TRANSACTION, "tx-1", AttachmentCategory.TELEGRAPHIC_TRANSFER_SUPPORTING, 100);
			persist("p1", OwnerType.TRANSACTION, "tx-1", AttachmentCategory.TELEGRAPHIC_TRANSFER_SUPPORTING, 200);
			persist("p1", OwnerType.TRANSACTION, "tx-1", AttachmentCategory.TELEGRAPHIC_TRANSFER_RESPONSE,   300);

			long count = repository.countByOwnerTypeAndOwnerIdAndCategory(
					OwnerType.TRANSACTION, "tx-1", AttachmentCategory.TELEGRAPHIC_TRANSFER_SUPPORTING);

			assertThat(count).isEqualTo(2);
		}

		@Test
		void findByIdAndParticipantScopesByParticipant() {
			Attachment a = persist("p1", OwnerType.INVOICE, "owner-a", AttachmentCategory.INVOICE, 100);

			assertThat(repository.findByIdAndParticipantId(a.getId(), "p1")).isPresent();
			assertThat(repository.findByIdAndParticipantId(a.getId(), "p2")).isEmpty();
		}
	}

	@Nested
	class QuotaSum {

		@Test
		void sumsOnlyParticipantsAttachments() {
			persist("p1", OwnerType.INVOICE,     "owner-a", AttachmentCategory.INVOICE, 1_000);
			persist("p1", OwnerType.TRANSACTION, "tx-1",    AttachmentCategory.TELEGRAPHIC_TRANSFER_SUPPORTING, 2_500);
			persist("p2", OwnerType.INVOICE,     "owner-b", AttachmentCategory.INVOICE, 9_999);

			assertThat(repository.sumSizeBytesByParticipantId("p1")).isEqualTo(3_500L);
			assertThat(repository.sumSizeBytesByParticipantId("p2")).isEqualTo(9_999L);
			assertThat(repository.sumSizeBytesByParticipantId("p3")).isZero();
		}
	}

	@Nested
	class SoftDelete {

		@Test
		void softDeletedRowsExcludedByDefaultFilter() {
			Attachment a = persist("p1", OwnerType.INVOICE, "owner-a", AttachmentCategory.INVOICE, 100);
			a.setDeleted(java.time.LocalDateTime.now());
			em.merge(a);
			em.flush();
			em.clear();

			List<Attachment> result = repository.findAllByOwnerTypeAndOwnerIdOrderByCreatedAsc(
					OwnerType.INVOICE, "owner-a");
			Optional<Attachment> byId = repository.findById(a.getId());

			assertThat(result).isEmpty();
			assertThat(byId).isEmpty();
		}
	}
}
