package zw.co.innbucks.online.banking.repository;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.test.context.ActiveProfiles;
import zw.co.innbucks.online.banking.domain.enums.SafType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.SafTransaction;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@ActiveProfiles("test")
class SafTransactionRepositoryTest {

	@Autowired private TestEntityManager em;
	@Autowired private SafTransactionRepository repository;

	private Transaction savedTransaction() {
		Transaction tx = TestFixtures.transferTransaction();
		tx.setId(null);
		return em.persistFlushFind(tx);
	}

	private SafTransaction row(Transaction of, SafType type, TranStatus status) {
		return em.persistAndFlush(SafTransaction.builder().transaction(of).type(type).status(status).build());
	}

	// The table's unique constraint is (deleted, type, originalTransactionId), and deleted is NULL on every live
	// row. NULLs never collide, so the constraint does NOT stop a second live row of the same kind for the same
	// transaction — which is why a caller that must act once per transaction has to count, and why this passes.
	@Test
	@DisplayName("a transaction can have two live rows of one kind, and the count says so")
	void countsEveryLiveRowOfThatKindWhateverBecameOfIt() {
		Transaction entry = savedTransaction();
		row(entry, SafType.BULK_DEBIT_REVERSAL, TranStatus.PENDING);
		row(entry, SafType.BULK_DEBIT_REVERSAL, TranStatus.ABORTED);

		assertThat(repository.countByTransactionAndType(entry.getId(), SafType.BULK_DEBIT_REVERSAL)).isEqualTo(2);
	}

	@Test
	@DisplayName("rows of another kind, of another transaction, or deleted are not counted")
	void countsOnlyThatTransactionsLiveRowsOfThatKind() {
		Transaction entry = savedTransaction();
		Transaction other = savedTransaction();
		row(entry, SafType.BULK_DEBIT_REVERSAL, TranStatus.PENDING);
		row(entry, SafType.DEBIT_REVERSAL, TranStatus.PENDING);
		row(other, SafType.BULK_DEBIT_REVERSAL, TranStatus.PENDING);
		SafTransaction removed = SafTransaction.builder().transaction(entry).type(SafType.BULK_DEBIT_REVERSAL)
				.status(TranStatus.PENDING).build();
		removed.setDeleted(LocalDateTime.now());
		em.persistAndFlush(removed);
		em.clear();

		assertThat(repository.countByTransactionAndType(entry.getId(), SafType.BULK_DEBIT_REVERSAL)).isEqualTo(1);
		assertThat(repository.countByTransactionAndType("no-such-transaction", SafType.BULK_DEBIT_REVERSAL)).isZero();
	}
}
