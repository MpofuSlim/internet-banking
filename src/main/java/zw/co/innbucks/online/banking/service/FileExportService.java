package zw.co.innbucks.online.banking.service;


import zw.co.innbucks.online.banking.domain.enums.ReportType;

import java.io.ByteArrayInputStream;

public interface FileExportService {

	ByteArrayInputStream generateAccountStatement(String accountId, String reference, ReportType reportType);

	ByteArrayInputStream generateTransactionConfirmation(String transactionId);

	ByteArrayInputStream generateBatchReport(String clientId, String batchId);

	ByteArrayInputStream generateDetailedBatchReport(String clientId, String batchId);

	ByteArrayInputStream generateFailedPaymentsExtract(String clientId, String batchId);

	ByteArrayInputStream generateServiceRequestConfirmation(String clientId, String requestId);

}
