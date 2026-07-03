package zw.co.innbucks.online.banking.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.multipart.MultipartFile;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.enums.DebitMode;
import zw.co.innbucks.online.banking.domain.enums.BatchEntryValidationMode;
import zw.co.innbucks.online.banking.domain.enums.BatchType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.Batch;
import zw.co.innbucks.online.banking.domain.model.Transaction;

import java.util.List;
import java.util.Optional;

import zw.co.innbucks.core.dto.enums.Currency;

public interface BatchService extends JpaCrudService<Batch> {

	ActionResponseDto initiateApproval(String batchId);

	Batch getAndValidateClientBatch(String clientId, String batchId);

	Batch cancelBatch(String batchId);

	ActionResponseDto processApproval(ActionApprovalRequest approvalRequest);

	ActionResponseDto processBatchUpload(MultipartFile batchFile, String batchReference,
	                                     String batchSourceAccountId, String sourceAccountName,
	                                     String sourceAccountBranch,
	                                     BatchType batchType, String batchImttWaiverReason,
	                                     DebitMode debitMode,
	                                     BatchEntryValidationMode batchEntryValidationMode,
	                                     String addBeneficiaryDetailsOnStatement,
	                                     Optional<Currency> currency,
	                                     boolean multiSourceAccount);

	List<Batch> getClientBatches(String clientId);

	Page<Batch> getClientBatches(String clientId, Pageable pageable);

	Page<Batch> searchClientBatchesByReference(String clientId, String reference, Pageable pageable);

	/** Department-scoped variants — pass a non-null groupId to filter to one department; null = all. */
	Page<Batch> getClientBatches(String clientId, String groupId, Pageable pageable);

	Page<Batch> searchClientBatchesByReference(String clientId, String groupId, String reference, Pageable pageable);

	List<Batch> geBatchesByStatuses(List<TranStatus> statuses);

	/** Atomically claims a batch for bulk debit ({@code from} → {@code to}); returns 1 if this
	 *  node won the row, 0 if another node/cycle already claimed it. See
	 *  {@link zw.co.innbucks.online.banking.repository.BatchRepository#claimForBulkDebit}. */
	int claimForBulkDebit(String batchId, TranStatus from, TranStatus to);

	Optional<Batch> getClientBatch(String clientId, String batchId);

	List<Transaction> getClientBatchTransactions(String clientId, String batchId);

}
