package zw.co.innbucks.online.banking.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.RecurringPaymentExecutionSummary;
import zw.co.innbucks.online.banking.domain.model.RecurringPayment;
import zw.co.innbucks.online.banking.domain.model.Transaction;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface RecurringPaymentService extends JpaCrudService<RecurringPayment> {

	ActionResponseDto initiate(RecurringPayment payment);

	RecurringPayment processApproval(ActionApprovalRequest request);

	void cancel(String paymentId);

	void pause(String paymentId);

	void resume(String paymentId);

	List<RecurringPayment> getClientRecurringPayments(String clientId);

	Optional<RecurringPayment> getClientRecurringPayment(String clientId, String paymentId);

	Page<RecurringPayment> getClientRecurringPaymentsPaged(String clientId, Pageable pageable);

	Page<RecurringPayment> searchClientRecurringPayments(String clientId, String search, Pageable pageable);

	RecurringPaymentExecutionSummary getExecutionSummary(String clientId, String paymentId);

	Page<Transaction> getExecutionHistory(String clientId, String paymentId, Pageable pageable);

	long countActiveSchedulesByBeneficiary(String clientId, String beneficiaryAccount);

	List<RecurringPayment> getDuePayments(LocalDate executionDate);

	void executePayment(RecurringPayment payment);
}
