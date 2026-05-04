package zw.co.innbucks.online.banking.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.StandingOrderExecutionSummary;
import zw.co.innbucks.online.banking.domain.model.StandingOrder;
import zw.co.innbucks.online.banking.domain.model.Transaction;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface StandingOrderService extends JpaCrudService<StandingOrder> {

	ActionResponseDto initiate(StandingOrder order);

	StandingOrder processApproval(ActionApprovalRequest request);

	void cancel(String orderId);

	void pause(String orderId);

	void resume(String orderId);

	List<StandingOrder> getClientStandingOrders(String clientId);

	Optional<StandingOrder> getClientStandingOrder(String clientId, String orderId);

	Page<StandingOrder> getClientStandingOrdersPaged(String clientId, Pageable pageable);

	Page<StandingOrder> searchClientStandingOrders(String clientId, String search, Pageable pageable);

	StandingOrderExecutionSummary getExecutionSummary(String clientId, String orderId);

	Page<Transaction> getExecutionHistory(String clientId, String orderId, Pageable pageable);

	List<StandingOrder> getDueOrders(LocalDate executionDate, int limit);

	void executeOrder(StandingOrder order);
}
