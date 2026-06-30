package zw.co.innbucks.online.banking.service;


import zw.co.innbucks.online.banking.domain.enums.ReportType;
import zw.co.innbucks.online.banking.domain.model.Transaction;

import java.io.ByteArrayInputStream;

public interface FileExportService {

	ByteArrayInputStream generateAccountStatement(String accountId, String reference, ReportType reportType);

	ByteArrayInputStream generateTransactionConfirmation(String transactionId);

	ByteArrayInputStream generateTransactionConfirmation(Transaction transaction);

	ByteArrayInputStream generateTelegraphicTransferApplication(Transaction transaction);

	ByteArrayInputStream generateTelegraphicTransferAdvice(Transaction transaction);

	ByteArrayInputStream generateBatchReport(String clientId, String batchId);

	ByteArrayInputStream generateDetailedBatchReport(String clientId, String batchId);

	ByteArrayInputStream generateBatchEntriesReport(String clientId, String batchId);

	ByteArrayInputStream generateFailedPaymentsExtract(String clientId, String batchId);

	ByteArrayInputStream generateServiceRequestConfirmation(String clientId, String requestId);

	ByteArrayInputStream generateServiceRequestBatchConfirmation(String clientId, String batchId);

	ByteArrayInputStream generateServiceRequestBatchDetailedReport(String clientId, String batchId);

	ByteArrayInputStream generateApprovalTierProfile(String clientId);

}
