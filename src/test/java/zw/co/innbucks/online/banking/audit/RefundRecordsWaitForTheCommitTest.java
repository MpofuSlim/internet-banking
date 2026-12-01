package zw.co.innbucks.online.banking.audit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.SafType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.AuditLog;
import zw.co.innbucks.online.banking.domain.model.SafTransaction;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.repository.AuditLogRepository;
import zw.co.innbucks.online.banking.repository.SafTransactionRepository;
import zw.co.innbucks.online.banking.service.AuditFallbackService;
import zw.co.innbucks.online.banking.service.SafTransactionService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.impl.SafTransactionServiceImpl;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// A settle writes a refund's row in the SAME transaction as the payment's outcome: both commit, or neither. The
// trail has to follow the row — a "refund queued" for a row that was rolled back tells back office that money is
// on its way which nothing will ever send.
//
// The other tests of this take that on trust (a mocked publisher is called; what Spring then does is not their
// business). Here it is Spring's own transaction and event machinery, the real publisher, the real listener and
// the row writer as Spring really hands it out — behind its transactional proxy — with only the two ends
// replaced: the table of rows, and the table of audit records.
class RefundRecordsWaitForTheCommitTest {

	/**
	 * A transaction manager with nothing behind it: begin, commit and roll back are Spring's own bookkeeping.
	 * It counts the transactions it is asked to begin, which is how a test sees whether writing a row opened one.
	 */
	static final class NothingBehindIt extends AbstractPlatformTransactionManager {

		final AtomicInteger begun = new AtomicInteger();

		@Override
		protected Object doGetTransaction() {
			return new Object();
		}

		@Override
		protected void doBegin(Object transaction, TransactionDefinition definition) {
			begun.incrementAndGet();
		}

		@Override
		protected void doCommit(DefaultTransactionStatus status) {
		}

		@Override
		protected void doRollback(DefaultTransactionStatus status) {
		}
	}

	// @EnableTransactionManagement is what makes @Transactional and @TransactionalEventListener mean anything.
	// @Async is left switched off, so the listener writes on the calling thread and the test can look straight
	// afterwards.
	@Configuration
	@EnableTransactionManagement
	static class Wiring {

		@Bean
		NothingBehindIt transactionManager() {
			return new NothingBehindIt();
		}

		@Bean
		SystemSettingService systemSettingService() {
			SystemSettingService settings = mock(SystemSettingService.class);
			when(settings.isFeatureEnabled(SystemSettingService.AUDIT_ENABLED_KEY)).thenReturn(true);
			return settings;
		}

		@Bean
		AuditLogRepository auditLogRepository() {
			return mock(AuditLogRepository.class);
		}

		@Bean
		AuditFallbackService auditFallbackService() {
			return mock(AuditFallbackService.class);
		}

		@Bean
		AuditEventPublisher auditEventPublisher(ApplicationEventPublisher events, SystemSettingService settings) {
			return new AuditEventPublisher(events, settings);
		}

		@Bean
		AuditEventListener auditEventListener(AuditLogRepository trail, AuditFallbackService fallback) {
			return new AuditEventListener(trail, fallback);
		}

		@Bean
		SafTransactionRepository safTransactionRepository() {
			SafTransactionRepository table = mock(SafTransactionRepository.class);
			when(table.saveAndFlush(any(SafTransaction.class))).thenAnswer(save -> save.getArgument(0));
			return table;
		}

		@Bean
		SafTransactionService safTransactionService(SafTransactionRepository table, AuditEventPublisher publisher) {
			return new SafTransactionServiceImpl(table, publisher);
		}
	}

	private AnnotationConfigApplicationContext spring;
	private NothingBehindIt manager;
	private TransactionTemplate transaction;
	private AuditEventPublisher publisher;
	private AuditLogRepository trail;
	private SafTransactionService rows;

	@BeforeEach
	void setUp() {
		spring = new AnnotationConfigApplicationContext(Wiring.class);
		manager = spring.getBean(NothingBehindIt.class);
		transaction = new TransactionTemplate(spring.getBean(PlatformTransactionManager.class));
		publisher = spring.getBean(AuditEventPublisher.class);
		trail = spring.getBean(AuditLogRepository.class);
		rows = spring.getBean(SafTransactionService.class);
	}

	@AfterEach
	void tearDown() {
		spring.close();
	}

	private static Transaction payment() {
		Transaction payment = TestFixtures.transferTransaction();
		payment.setExtendedType(ExtendedType.BANK_TO_WALLET);
		return payment;
	}

	private static SafTransaction aRefundToQueue() {
		return SafTransaction.builder().transaction(payment()).type(SafType.DEBIT_REVERSAL)
				.status(TranStatus.PENDING).build();
	}

	private static AuditLog a(AuditAction action, AuditResult result) {
		return argThat(kept -> kept != null && kept.getAction() == action && kept.getResult() == result);
	}

	// What is under test is the row writer as the application gets it: wrapped by Spring, its @Transactional read.
	@Test
	void theRowWriterIsTheOneSpringHandsOut() {
		assertThat(AopUtils.isAopProxy(rows)).isTrue();
	}

	@Test
	void aRefundQueuedInsideASettleIsKeptOnlyOnceTheSettleCommits() {
		transaction.executeWithoutResult(settle -> {
			rows.post(aRefundToQueue());

			verify(trail, never()).save(any());           // the row is not there yet, and neither is its record
		});

		verify(trail).save(a(AuditAction.TRANSACTION_REFUND_QUEUED, AuditResult.SUCCESS));
		// the row was written in the SETTLE's transaction — the one the template opened — and in no other
		assertThat(manager.begun).hasValue(1);
	}

	@Test
	void aRefundQueuedInsideASettleThatIsRolledBackIsNeverKept() {
		transaction.executeWithoutResult(settle -> {
			rows.post(aRefundToQueue());
			settle.setRollbackOnly();
		});

		verify(trail, never()).save(any());
	}

	// The dispatch queues with no transaction open. Writing the row must not open one around the row and its
	// record: a failure under the publisher that marked such a transaction rollback-only would take the refund's
	// row with it. (This class is @Transactional as a whole; the override is SUPPORTS so that it stays as the
	// inherited method was. With REQUIRED here, one transaction would be begun.)
	@Test
	void aRefundQueuedWithNoTransactionOpenOpensNoneAndIsKeptAtOnce() {
		rows.post(aRefundToQueue());

		assertThat(manager.begun).hasValue(0);
		verify(trail).save(a(AuditAction.TRANSACTION_REFUND_QUEUED, AuditResult.SUCCESS));
	}

	// The other half of the publisher's rule, and the reason a row written off inside a settle is recorded by
	// the settle AFTER its transaction, never from inside it: a FAILURE is kept at once, whatever becomes of the
	// transaction around it. That is right for a failure that is the reason a transaction rolls back. Said from
	// inside a settle it would leave "a refund is owed" on a payment whose settle never happened.
	@Test
	void aRecordThatSaysNothingGivesTheMoneyBackDoesNotWaitForAnyone() {
		transaction.executeWithoutResult(settle -> {
			publisher.publish(RefundAudit.notAutomatic(payment(), "why"));
			settle.setRollbackOnly();
		});

		verify(trail).save(a(AuditAction.TRANSACTION_REFUND_NOT_AUTOMATIC, AuditResult.FAILURE));
	}
}
