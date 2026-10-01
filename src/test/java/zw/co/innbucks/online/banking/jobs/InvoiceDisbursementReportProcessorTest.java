package zw.co.innbucks.online.banking.jobs;

import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.cp.CPSubsystem;
import com.hazelcast.cp.lock.FencedLock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.online.banking.domain.dto.NotificationRecipients;
import zw.co.innbucks.online.banking.domain.enums.RecipientList;
import zw.co.innbucks.online.banking.domain.model.Invoice;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.SystemSettingService;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InvoiceDisbursementReportProcessorTest {

	@Mock private InvoiceDiscountingService invoiceDiscountingService;
	@Mock private NotificationService       notificationService;
	@Mock private SystemSettingService      systemSettingService;
	@Mock private HazelcastInstance         hazelcastInstance;
	@Mock private CPSubsystem               cpSubsystem;
	@Mock private FencedLock                lock;

	private InvoiceDisbursementReportProcessor processor;

	@BeforeEach
	void setUp() {
		processor = new InvoiceDisbursementReportProcessor(invoiceDiscountingService, notificationService,
				systemSettingService, hazelcastInstance);
		lenient().when(hazelcastInstance.getCPSubsystem()).thenReturn(cpSubsystem);
		lenient().when(cpSubsystem.getLock(anyString())).thenReturn(lock);
		lenient().when(lock.tryLock()).thenReturn(true);
		lenient().when(systemSettingService.getRecipients(RecipientList.INVOICE_DISBURSEMENT_REGISTER))
				.thenReturn(new NotificationRecipients(List.of("credit@bank.test"), List.of()));
		lenient().when(invoiceDiscountingService.disbursementRegisterCsv(any())).thenReturn("csv".getBytes());
	}

	/** D7: the previous business day — and on a Monday that is Friday, Saturday and Sunday together. */
	@Test
	@DisplayName("a weekday covers the previous day; Monday covers Friday to Sunday")
	void windowStarts() {

		assertThat(InvoiceDisbursementReportProcessor.windowStart(LocalDate.of(2026, 9, 16)))   // Wednesday
				.isEqualTo(LocalDate.of(2026, 9, 15));
		assertThat(InvoiceDisbursementReportProcessor.windowStart(LocalDate.of(2026, 9, 21)))   // Monday
				.isEqualTo(LocalDate.of(2026, 9, 18));
	}

	@Test
	@DisplayName("queries [start 00:00, today 00:00) and emails the CSV to the configured list")
	void sendsTheRegisterForTheWindow() {

		when(invoiceDiscountingService.getDisbursedBetween(any(), any())).thenReturn(List.of(new Invoice()));

		processor.sendRegisterFor(LocalDate.of(2026, 9, 21));   // Monday

		verify(invoiceDiscountingService).getDisbursedBetween(
				LocalDateTime.of(2026, 9, 18, 0, 0), LocalDateTime.of(2026, 9, 21, 0, 0));
		var subject = ArgumentCaptor.forClass(String.class);
		var attachmentName = ArgumentCaptor.forClass(String.class);
		verify(notificationService).sendEmail(eq(new String[]{"credit@bank.test"}), any(), any(),
				subject.capture(), anyString(), any(ByteArrayInputStream.class), attachmentName.capture());
		assertThat(subject.getValue()).contains("18 Sep 2026 to 20 Sep 2026");
		assertThat(attachmentName.getValue()).isEqualTo("Invoice-Disbursement-Register-2026-09-20.csv");
	}

	/** Silence must never look like a quiet day: an empty window still sends, and says so. */
	@Test
	@DisplayName("an empty window still sends, saying nothing was paid out")
	void emptyWindowStillSends() {

		when(invoiceDiscountingService.getDisbursedBetween(any(), any())).thenReturn(List.of());

		processor.sendRegisterFor(LocalDate.of(2026, 9, 16));

		var body = ArgumentCaptor.forClass(String.class);
		verify(notificationService).sendEmail(any(), any(), any(), anyString(), body.capture(),
				any(ByteArrayInputStream.class), anyString());
		assertThat(body.getValue()).contains("No invoice discounting payouts were made on 15 Sep 2026");
	}

	@Test
	@DisplayName("with nobody configured nothing is sent — and the log says so")
	void noRecipientsSendsNothing() {

		when(systemSettingService.getRecipients(RecipientList.INVOICE_DISBURSEMENT_REGISTER))
				.thenReturn(NotificationRecipients.NONE);

		processor.sendRegisterFor(LocalDate.of(2026, 9, 16));

		verify(invoiceDiscountingService, never()).getDisbursedBetween(any(), any());
		verify(notificationService, never()).sendEmail(any(), any(), any(), anyString(), anyString(),
				any(ByteArrayInputStream.class), anyString());
	}

	@Test
	@DisplayName("one node sends: the cluster lock decides")
	void anotherNodeHoldingTheLockSkips() {

		when(lock.tryLock()).thenReturn(false);

		processor.sendDailyRegister();

		verify(notificationService, never()).sendEmail(any(), any(), any(), anyString(), anyString(),
				any(ByteArrayInputStream.class), anyString());
	}
}
