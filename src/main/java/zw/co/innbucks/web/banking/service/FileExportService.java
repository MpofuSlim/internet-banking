package zw.co.innbucks.web.banking.service;


import zw.co.innbucks.web.banking.domain.enums.ReportType;

import java.io.ByteArrayInputStream;

public interface FileExportService {

	ByteArrayInputStream downloadAccountStatement(String accountId, String reference, ReportType reportType);

}
