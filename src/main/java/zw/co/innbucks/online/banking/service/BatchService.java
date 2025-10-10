package zw.co.innbucks.online.banking.service;

import org.springframework.web.multipart.MultipartFile;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.enums.BatchDebitMode;
import zw.co.innbucks.online.banking.domain.enums.BatchEntryValidationMode;
import zw.co.innbucks.online.banking.domain.enums.BatchType;
import zw.co.innbucks.online.banking.domain.model.Batch;
import zw.co.innbucks.online.banking.domain.model.Transaction;

import java.util.List;
import java.util.Optional;

public interface BatchService extends JpaCrudService<Batch> {

	ActionResponseDto initiateApproval(String batchId);

	Batch getAndValidateClientBatch(String clientId, String batchId);

	Batch cancelBatch(String batchId);

	ActionResponseDto processApproval(ActionApprovalRequest approvalRequest);

	ActionResponseDto processBatchUpload(MultipartFile batchFile, String batchReference,
	                                     String batchSourceAccountId, BatchType batchType,
	                                     String batchImttWaiverReason, BatchDebitMode batchDebitMode,
	                                     BatchEntryValidationMode batchEntryValidationMode,
	                                     String addBeneficiaryDetailsOnStatement);

	List<Batch> getClientBatches(String clientId);

	List<Batch> getPendingBatches();

	Optional<Batch> getClientBatch(String clientId, String batchId);

	List<Transaction> getClientBatchTransactions(String clientId, String batchId);

}
