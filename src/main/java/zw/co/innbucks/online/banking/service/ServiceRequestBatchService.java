package zw.co.innbucks.online.banking.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.multipart.MultipartFile;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.model.ServiceRequest;
import zw.co.innbucks.online.banking.domain.model.ServiceRequestBatch;

import java.util.List;
import java.util.Optional;

public interface ServiceRequestBatchService extends JpaCrudService<ServiceRequestBatch> {

	ActionResponseDto processBatchUpload(MultipartFile batchFile, String reference, String sourceAccountId,
	                                     String feeAccountId, List<String> notificationEmails);

	ActionResponseDto initiateApproval(String batchId);

	ServiceRequestBatch cancelRequest(String batchId);

	ActionResponseDto processApproval(ActionApprovalRequest approvalRequest);

	Page<ServiceRequestBatch> getClientBatches(String clientId, Pageable pageable);

	Page<ServiceRequestBatch> searchClientBatches(String clientId, String search, Pageable pageable);

	Page<ServiceRequest> getBatchInstructions(String clientId, String batchId, Pageable pageable);

	// Unpaginated child list — used by the combined PDF / consolidated email to enumerate every instruction.
	List<ServiceRequest> listBatchInstructions(String batchId);

	Optional<ServiceRequestBatch> getClientBatch(String clientId, String batchId);

}
