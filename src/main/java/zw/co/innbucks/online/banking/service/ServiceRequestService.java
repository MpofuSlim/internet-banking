package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.model.ServiceRequest;

import java.util.List;

public interface ServiceRequestService extends JpaCrudService<ServiceRequest> {

	ActionResponseDto initiate(ServiceRequest serviceRequest);

	ActionResponseDto initiateApproval(String requestId);

	ServiceRequest cancelRequest(String requestId);

	ServiceRequest processApproval(ActionApprovalRequest approvalRequest);

	List<ServiceRequest> getClientServiceRequests(String clientId);
}
