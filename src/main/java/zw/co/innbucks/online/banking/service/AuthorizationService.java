package zw.co.innbucks.online.banking.service;

import org.springframework.scheduling.annotation.Async;
import zw.co.innbucks.core.dto.auth.ActionTokenRequestDto;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;

import java.math.BigDecimal;

public interface AuthorizationService {

	ActionResponseDto initiateAction(QueuedAction actionRequest);

	// Amount-aware overload — callers for amount-bearing actions (Transaction, Batch, CashInstruction,
	// Standing Order execution) pass the amount + currency. The implementation computes the required
	// tier for TIERED participants and sets it on the QueuedAction before persisting. For non-TIERED
	// participants the amount/currency are ignored. Use the no-arg overload for amount-less actions
	// (add beneficiary, add/remove account, standing-order setup).
	ActionResponseDto initiateAction(QueuedAction actionRequest, BigDecimal amount, Currency currency);

	ActionResponseDto initiateActionApproval(QueuedAction actionRequest);

	ActionResponseDto authorizeAction(ActionApprovalRequest request, QueuedAction queuedAction);

	ActionResponseDto resendActionToken(ActionTokenRequestDto request, boolean userAlternativeDeliveryChannel);

	@Async
	void clearPendingAuthActions(String userId);
}
