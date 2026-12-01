package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.SafType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.SafTransaction;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.repository.SafTransactionRepository;
import zw.co.innbucks.online.banking.support.TestFixtures;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

// Every refund the system queues starts as a row written here, whoever asked for it. So this is the one place
// that records it on the payment's audit trail, and nobody who queues a refund can forget to.
// (That the record is only KEPT once the row's transaction commits is RefundRecordsWaitForTheCommitTest's.)
@ExtendWith(MockitoExtension.class)
class SafTransactionServiceImplTest {

	@Mock private SafTransactionRepository repository;
	@Mock private AuditEventPublisher auditEventPublisher;

	private SafTransactionServiceImpl service;

	@BeforeEach
	void setUp() {
		service = new SafTransactionServiceImpl(repository, auditEventPublisher);
		lenient().when(repository.saveAndFlush(any(SafTransaction.class))).thenAnswer(save -> {
			SafTransaction saved = save.getArgument(0);
			saved.setId("saf-1");
			return saved;
		});
	}

	private Transaction payment() {
		Transaction payment = TestFixtures.transferTransaction();
		payment.setExtendedType(ExtendedType.BANK_TO_WALLET);
		return payment;
	}

	@Test
	void aRowThatWaitsToBeSentIsRecordedAsARefundQueuedOnceItIsWritten() {
		Transaction payment = payment();

		SafTransaction written = service.post(SafTransaction.builder().transaction(payment)
				.type(SafType.DEBIT_REVERSAL).status(TranStatus.PENDING).build());

		assertThat(written.getId()).isEqualTo("saf-1");
		// written first: the record names the row, and must never exist for a row that could not be written
		InOrder order = inOrder(repository, auditEventPublisher);
		order.verify(repository).saveAndFlush(any(SafTransaction.class));
		order.verify(auditEventPublisher).publish(any());
		var published = ArgumentCaptor.forClass(AuditEvent.class);
		verify(auditEventPublisher).publish(published.capture());
		AuditEvent event = published.getValue();
		assertThat(event.getAction()).isEqualTo(AuditAction.TRANSACTION_REFUND_QUEUED);
		assertThat(event.getResult()).isEqualTo(AuditResult.SUCCESS);
		assertThat(event.getResourceId()).isEqualTo(payment.getId());
		assertThat(event.getDetails()).containsEntry("refundRowId", "saf-1");
	}

	// A row written off at birth is written like any other — and says nothing from here. Why it was written off
	// is known to whoever decided it, and they record it; a second record from here would be the same decision
	// said twice, the second time without its reason.
	@Test
	void aRowWrittenOffAtBirthIsWrittenAndLeftToWhoeverDecidedIt() {
		SafTransaction marker = SafTransaction.builder().transaction(payment()).type(SafType.BULK_DEBIT_REVERSAL)
				.status(TranStatus.ABORTED).responseDescription("Bulk debit reversals are disabled").build();

		assertThat(service.post(marker).getId()).isEqualTo("saf-1");

		verify(repository).saveAndFlush(marker);
		verify(auditEventPublisher).publish(null);          // nothing to say: the publisher ignores it
	}

	// A row that could not be written is not a refund queued. The failure reaches whoever asked for the row.
	@Test
	void aRowThatCannotBeWrittenRecordsNothing() {
		when(repository.saveAndFlush(any(SafTransaction.class))).thenThrow(new IllegalStateException("database away"));

		assertThatThrownBy(() -> service.post(SafTransaction.builder()
				.transaction(payment()).type(SafType.DEBIT_REVERSAL).status(TranStatus.PENDING).build()))
				.isInstanceOf(IllegalStateException.class);

		verifyNoInteractions(auditEventPublisher);
	}

	// This class is @Transactional as a whole, and Spring applies a class-level attribute to the methods the
	// class itself DECLARES. The method post() overrides is inherited from core and so never had a transaction
	// of this service's: the row was committed by the repository alone, or with the caller's transaction when it
	// had one. An override is this class's own method. Left alone it would open a transaction around the row AND
	// its audit record, and anything under the publisher that marked that transaction rollback-only would take
	// the refund's row with it. SUPPORTS keeps what there was.
	@Test
	void writingARowStillOpensNoTransactionOfItsOwn() throws NoSuchMethodException {
		var attributes = new AnnotationTransactionAttributeSource();

		var writing = attributes.getTransactionAttribute(
				SafTransactionServiceImpl.class.getMethod("post", SafTransaction.class), SafTransactionServiceImpl.class);

		assertThat(writing).isNotNull();
		assertThat(writing.getPropagationBehavior()).isEqualTo(TransactionDefinition.PROPAGATION_SUPPORTS);
		// ... which is what an inherited method has always had here: none at all. (If this ever stops being
		// true, the paragraph above needs reading again.)
		assertThat(attributes.getTransactionAttribute(
				SafTransactionServiceImpl.class.getMethod("put", AbstractEntity.class), SafTransactionServiceImpl.class))
				.isNull();
	}
}
