package zw.co.innbucks.online.banking.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.model.ServiceRequest;

public interface ServiceRequestService extends JpaCrudService<ServiceRequest> {

	ActionResponseDto initiate(ServiceRequest serviceRequest);

	ActionResponseDto initiateApproval(String requestId);

	ServiceRequest cancelRequest(String requestId);

	ServiceRequest processApproval(ActionApprovalRequest approvalRequest);

	Page<ServiceRequest> getClientServiceRequests(String clientId, Pageable pageable);

	Page<ServiceRequest> searchClientServiceRequests(String clientId, String search, Pageable pageable);
}
